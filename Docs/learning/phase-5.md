# Phase 5: Deterministic Diff Engine — Learning Walkthrough

## 1. Overview & Mechanics
Phase 5 implements the deterministic diffing, change classification, anomaly detection, and summary generation engine in package `com.marketscout.diff`.

Per **Rule A4**, the Large Language Model is strictly confined to Phase 4 extraction. The entire diffing lifecycle—detecting price changes, matching renamed plans, recognizing reworded features, calculating deltas, classifying severity (`HIGH`, `MEDIUM`, `LOW`), detecting suspicious anomalies, and formatting notification text—is implemented in **100% deterministic pure Java**. Zero LLM tokens, zero prompts, and zero machine learning models are used in this phase.

An ArchUnit rule in `ArchitectureTest` strictly enforces that `com.marketscout.diff..` has zero dependencies on `com.marketscout.extract.llm..`.

### Diff Pipeline Flow
When a crawl yields a newly extracted candidate snapshot (`candidate`) against an existing stored baseline (`baseline`), `PricingDiffService` evaluates the change in six deterministic stages:

1. **Tier Alignment & Rename Detection (`TierMatcher`):**
   - **Pass 1 (Exact Key Matching):** Tiers are matched by `tier_key` (canonical normalized lowercase slug, e.g. `"pro"`).
   - **Pass 2 (Rename Detection):** Unmatched baseline and candidate tiers are compared using normalized feature key sets:
     - Jaccard similarity: $J(A, B) = \frac{|A \cap B|}{|A \cup B|}$.
     - A tier is classified as **renamed** (`TierRename`) if:
       - Feature Jaccard overlap $J \ge 0.60$, OR
       - Monthly price is identical and feature Jaccard overlap $J \ge 0.40$.
   - Any remaining unmatched baseline tiers are flagged as `removedTiers`.
   - Any remaining unmatched candidate tiers are flagged as `addedTiers`.

2. **Feature Alignment (`FeatureMatcher` & `JaroWinkler`):**
   - For matched or renamed tiers, features are compared to identify genuine additions and removals.
   - A candidate feature is deemed equivalent to a baseline feature (producing zero change events) if ANY of the following hold:
     1. Exact normalized feature string match.
     2. Jaro-Winkler string distance $\ge 0.93$.
     3. One normalized feature key's token set is a complete subset of the other (e.g. `"Unlimited API Access"` vs `"API access: unlimited"`).
   - Unmatched candidate features are recorded as `addedFeatures`.
   - Unmatched baseline features are recorded as `removedFeatures`.

3. **Numeric Price & Contract Diffing (`PricingDiffService`):**
   - Evaluates both `monthlyPrice` and `annualMonthlyPrice` per tier using `BigDecimal` (**Rule A6**):
     - `deltaAmount = new - old`
     - `deltaPercent = (new - old) / old * 100` at scale 2 with `RoundingMode.HALF_UP` (or `null` if `old` is 0 or `null`).
   - Tracks transitions between numerical pricing and "Contact sales" (`null`).
   - Detects currency changes (`CurrencyChange`) and pricing model changes (`PricingModelChange`).

4. **Severity Classification (`SeverityClassifier`):**
   Per Section 7.4 of the build plan:
   - **`HIGH`:** Monthly price delta $\ge 10.00\%$; tier added or removed; currency changed; pricing model changed (e.g. `FLAT` to `FREE` or `CUSTOM`).
   - **`MEDIUM`:** Monthly price delta $< 10.00\%$; annual price change; tier renamed; feature removed.
   - **`LOW`:** Features added only; billing note changed.

5. **Strict Anomaly Detection (`AnomalyDetector`):**
   Flags anomalies requiring manual administrator review (`NEEDS_REVIEW`) before alerts can fire:
   - `PRICE_TO_ZERO`: Positive monthly price dropping to $0.00.
   - `PRICE_DROP_OVER_80`: Strictly $> 80.00\%$ price drop (i.e. `-80.01%` is an anomaly; `-80.00%` is not).
   - `PRICE_RISE_OVER_300`: Strictly $> 300.00\%$ price rise (i.e. `+300.01%` is an anomaly; `+300.00%` is not).
   - `TIER_COUNT_CHANGE_OVER_50_PERCENT`: Strictly $> 50.00\%$ relative change in total tier count.
   - `ALL_PRICES_CHANGED`: 3 or more tiers all changing monthly price in a single scan.
   - Pipeline anomalies: `SOURCE_TRUNCATED`, `INJECTION_SUSPECTED`, `EXTRACTION_UNSTABLE`.

6. **Sanitized Summary Assembly (`SummaryBuilder`):**
   - Formats human-readable alert cards from fixed Java templates (e.g. `"Pro: monthly price USD 49.00 to USD 39.00 (-20.41%)"`).
   - Strips control characters, angle brackets (`<`, `>`), code ticks (`` ` ``), and `@` mentions (**Rule S5**).
   - Truncates tier/feature strings to at most 60 characters to prevent UI/webhook bloat.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `TierMatcher.java`
* **Purpose:** Matches plans across crawls and detects renamed tiers without misclassifying them as simultaneous additions and deletions.
* **Block-by-Block Walkthrough:**
  - **Lines 31–48 (Pass 1: Key Matching):**
    Iterates over baseline and candidate tiers, matching tiers with identical normalized slugs (`tier_key`). Matched pairs are locked in `matchedPairs`.
  - **Lines 50–98 (Pass 2: Rename Heuristic):**
    Collects indices of all unmatched old and new tiers. For every candidate pair `(oldTier, newTier)`:
    - Computes Jaccard feature overlap: $J(A, B) = \frac{|A \cap B|}{|A \cup B|}$.
    - Checks whether $J \ge 0.60$ (majority of features preserved), OR ($J \ge 0.40$ AND monthly prices are exactly equal).
    - Pairs meeting the threshold are prioritized greedily by Jaccard score.
  - **Lines 100–120 (Resolution & TierRef Emission):**
    Pairs matching the rename threshold are added to `matchedPairs` and recorded in `renamedTiers` with the similarity score. Any lingering unmatched tiers are marked as added or removed.
* **Why it matters:** If a vendor renames "Starter" to "Basic" while keeping the price and features the same, a naive matcher would flag a removed tier and an added tier, triggering an erroneous `HIGH` severity alert. `TierMatcher` correctly classifies it as a `MEDIUM` rename.

### 2. `PricingDiffService.java`
* **Purpose:** Computes exact monetary arithmetic, coordinates sub-matchers, and builds the immutable `PricingDiff` and `DiffResult`.
* **Block-by-Block Walkthrough:**
  - **Lines 35–52 (Boundary Checks):**
    Handles null baseline (initial crawl) and null candidate (deletion), ensuring clean transitions without NullPointerExceptions.
  - **Lines 54–85 (Sub-Matcher Orchestration):**
    Delegates tier pairing to `TierMatcher`. For each matched tier pair, compares monthly and annual prices, model changes, and passes feature lists to `FeatureMatcher`.
  - **Lines 112–148 (Numeric Delta Calculation):**
    All math is executed in `BigDecimal`:
    ```java
    BigDecimal deltaAmount = newPrice.subtract(oldPrice);
    BigDecimal deltaPercent = deltaAmount.multiply(BigDecimal.valueOf(100))
        .divide(oldPrice, 2, RoundingMode.HALF_UP);
    ```
    If `oldPrice` is 0 or null, `deltaPercent` is set to `null` to avoid divide-by-zero errors.
  - **Lines 97–110 (Evaluation & Aggregation):**
    `evaluate(...)` combines `diff(...)`, `SeverityClassifier`, `AnomalyDetector`, and `SummaryBuilder` into a unified `DiffResult`.
* **Why it matters:** Floating point arithmetic (`double` or `float`) introduces precision errors (e.g. `49.0 - 39.0 = 9.999999999999998`). Pure `BigDecimal` guarantees mathematically exact deltas.

### 3. `AnomalyDetector.java`
* **Purpose:** Protects users and downstream webhook channels from adversarial prompt injections, LLM hallucinations, and scraping glitches by intercepting anomalous changes.
* **Block-by-Block Walkthrough:**
  - **Lines 28–38 (Pipeline Flag Mapping):**
    Directly forwards flags set by the content pipeline (`SOURCE_TRUNCATED`, `INJECTION_SUSPECTED`, `EXTRACTION_UNSTABLE`) into the anomaly list.
  - **Lines 40–75 (Price Anomaly Checks):**
    Evaluates price changes against mathematical boundary constants:
    - Detects `PRICE_TO_ZERO` when a positive price drops to 0.
    - Compares `deltaPercent` strictly against `-80.00` (`PRICE_DROP_OVER_80`) and `+300.00` (`PRICE_RISE_OVER_300`).
    - Counts monthly price changes; if $\ge 3$ tiers changed, flags `ALL_PRICES_CHANGED`.
  - **Lines 77–88 (Tier Count Volatility):**
    Computes relative tier count change $\frac{|\text{new} - \text{old}|}{\text{old}}$. If strictly $> 0.50$, flags `TIER_COUNT_CHANGE_OVER_50_PERCENT`.
* **Why it matters:** Catches situations where a site redesign wipes out 3 tiers, an attacker injects a prompt making all plans free, or the model extracted bogus numbers. Any flagged anomaly routes the event to `NEEDS_REVIEW` and blocks automated alerts.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q1: Why is $49 \to 39$ equal to $-20.41\%$ and why must it use `BigDecimal` with `HALF_UP`?
**Answer:** 
The percentage delta formula is:
$$\text{deltaPercent} = \frac{\text{new} - \text{old}}{\text{old}} \times 100 = \frac{39.00 - 49.00}{49.00} \times 100 = \frac{-10.00}{49.00} \times 100 = -20.408163...\%$$
Rounding to 2 decimal places using `RoundingMode.HALF_UP` (where 0.008 rounds up) yields exactly **`-20.41%`**. 
Using IEEE 754 floating-point `double` or `float` introduces binary representation errors (e.g. `49.0 - 39.0` becoming `9.999999999999998`), leading to unstable rounding, nondeterministic string representation, and fragile test assertions. `BigDecimal` provides exact decimal representation and arithmetic.

### Q2: Why fuzzy-match features using Jaro-Winkler and token-set containment?
**Answer:** 
SaaS marketing teams constantly make cosmetic tweaks to feature text (e.g. changing `"Unlimited API Access"` to `"API access: unlimited"`, or `"Priority email support"` to `"Priority email & support"`). If feature diffing used exact string matching, every cosmetic rephrasing or minor typo fix would be flagged as a removed feature and an added feature, triggering `MEDIUM` severity alerts and creating noise that desensitizes users. By combining Jaro-Winkler ($\ge 0.93$) and token-set containment, we filter out rewordings and alert users only when features are genuinely added or removed.

---

## 4. Break-It-on-Purpose Check
- **Experiment:** If the Jaro-Winkler feature similarity threshold is lowered from `0.93` to `0.50` in `FeatureMatcher.java`:
  - Completely different features (e.g. `"Phone support"` vs `"Slack alerts"`) would incorrectly be classified as equivalent.
  - `FeatureMatcherTest.addedAndRemovedFeaturesDetected` immediately fails because genuine feature additions and deletions are erroneously treated as matches.
- **Boundary Proof:**
  In `AnomalyDetectorTest.priceDropOver80Boundary`:
  - An exact 80.00% drop ($100 \to 20$) is asserted to produce **zero** anomalies.
  - An 80.01% drop ($100 \to 19.99$) is asserted to trigger `PRICE_DROP_OVER_80`.
  The test passes, verifying boundary precision.
