# Phase 11: Demo Mode, Deterministic Seed Data, and Interactive Scenario Engine

## 1. Plain-English Walkthrough: How Phase 11 Works

Phase 11 implements the interactive evaluation mode and realistic seed data for MarketScout AI. It enables prospective buyers, executives, and evaluators to test drive the platform immediately—without needing to configure an account, add real competitors, or burn production LLM quotas.

The demo environment is architected around the following key tenets:

1. **Read-Only Demo User with Single Action Exception (Threat F7):**
   - The demo user (`demo@marketscout.local`) is granted the `VIEWER` role in a designated demo workspace (`is_demo = true`).
   - `WorkspaceWriteGuard` blocks all mutating actions on competitors, monitored URLs, alert channels, team members, standard scan triggers, and change event reviews, returning `403 Forbidden`.
   - The only mutating action permitted for a demo session is `POST /api/v1/demo/scenario/{step}`.
   - Conversely, non-demo users attempting to invoke `POST /api/v1/demo/scenario/{step}` receive `403 Forbidden`.

2. **Strict Quota & Abuse Protections (Threats B7, F7):**
   - **Bucket4j Scenario Rate Limiter (`DemoScenarioRateLimiter`):** Enforces a global rate limit of **5 scenario runs per 10 minutes** across the entire application. The 6th request returns `429 Too Many Requests` with a `Retry-After: 120` header and a friendly explanation.
   - **Demo Workspace LLM Daily Budget:** `UsageService.hasAvailableLlmBudget(workspaceId)` verifies available daily LLM calls before any scenario is enqueued. If the quota is exhausted, a friendly `429 Too Many Requests` is returned.
   - **Bypassing Cooldown Safely:** While normal scans enforce a per-URL 60-second cooldown, `DemoService` bypasses this specific URL cooldown for the mock site so that evaluator interactions feel responsive, relying instead on the global 5-per-10-min rate limit and daily cap.

3. **Deterministic Fictional Seed Data (`DemoSeeder`):**
   - The database is seeded exclusively via Spring Data JPA entities with fixed seeds—never hand-written SQL.
   - Three fictional competitors (*Acme Analytics*, *Nimbus CRM*, *Orbit Billing* — strictly zero real corporate brand names) are generated with 6 months of historical baseline snapshots, `price_points` using `BigDecimal`, and realistic confirmed `change_events`.
   - A fourth competitor points directly to the live mock competitor container (`MOCK_BASE_URL + "/pricing"`).

4. **Zero-Delay Confirmation Engine (`ConfirmationPolicy`):**
   - In production, `HIGH` severity price changes enter `PENDING_CONFIRMATION` and wait for a second confirmation crawl after 15 minutes (`CONFIRM_DELAY_MINUTES`).
   - In demo workspaces, `ConfirmationPolicy.getDelayMinutes(workspaceId)` returns `0`. The second extraction/confirmation executes immediately, allowing evaluators to see the resulting change (e.g., `-20.41%`) in real time.

5. **Scheduled State Restoration (`NightlyDemoReset`):**
   - A `@Scheduled` job executes every night to revoke expired demo sessions, call `/__control/scenario` with `step: "reset"`, and reset the demo workspace back to its clean seeded baseline.

6. **Interactive Dashboard Evaluation Panel:**
   - On `/dashboard`, when `user.demoWorkspace === true`, an executive sandbox panel renders above the KPI cards with three scenario buttons: **Simulate price drop**, **Add a feature**, and **Reset**.
   - A live 5-step tracker polls the crawler status (`Queued` $\to$ `Fetched` $\to$ `Extracted` $\to$ `Change detected` $\to$ `Confirmed`) and displays the resulting delta inline.

---

## 2. Three Riskiest Files Explained Block by Block

### 1. `backend/src/main/java/com/marketscout/demo/DemoService.java`
This service handles the orchestration of the evaluator-triggered scenario steps.

```java
// Block 1: Scenario Step Whitelist & Quota Enforcements
String normalizedStep = step != null ? step.toLowerCase().trim() : "";
if (!ALLOWED_STEPS.contains(normalizedStep)) {
    throw new IllegalArgumentException("Unknown scenario step: " + step + ". Allowed steps: " + ALLOWED_STEPS);
}

// 1. Bucket4j global rate limit (5 per 10 minutes)
rateLimiter.checkRateLimit();

// 2. Demo workspace LLM budget check
if (!usageService.hasAvailableLlmBudget(workspaceId)) {
    throw new BudgetExceededException("Demo workspace daily AI extraction limit has been reached. Please check back tomorrow!");
}
```
- **Why this exists:** Public demo instances are prime targets for automated abuse and "denial-of-wallet" attacks. Restricting steps to a strict allowlist (`reset`, `price-drop`, `add-feature`, `remove-feature`) prevents arbitrary command execution. The Bucket4j token bucket stops rapid spam, while the budget check prevents public visitors from exceeding the workspace or global LLM allowance.

```java
// Block 2: Safe Outbound Control Dispatch via SafeHttpClient
String controlUrl = mockBaseUrl.replaceAll("/$", "") + "/__control/scenario";
try {
    Map<String, String> headers = Map.of("X-Mock-Token", mockToggleToken);
    safeHttpClient.postControlJson(controlUrl, "{\"step\":\"" + normalizedStep + "\"}", headers);
} catch (Exception e) {
    log.warn("[DemoService] Failed to notify mock control endpoint: {}", e.getMessage());
}
```
- **Why this exists:** In accordance with Rule **S1**, all outbound requests must route through `SafeHttpClient`. The control endpoint requires `X-Mock-Token` (validated with constant-time equality in the mock container). `SafeHttpClient.postControlJson` validates the URL through `UrlPolicy` (allowing `localhost:4000` via `SSRF_ALLOWED_PRIVATE_HOSTS` in dev/test) and never follows redirects.

```java
// Block 3: Enqueueing Manual Scan & Bypassing Cooldown
CrawlJob job = new CrawlJob();
job.setWorkspaceId(workspaceId);
job.setMonitoredUrlId(mockUrl.getId());
job.setKind("MANUAL");
job.setStatus("QUEUED");
job.setRunAt(clock.instant());
job.setAttempts(0);
job.setMaxAttempts(3);
job.setRequestedBy(userId);
job = crawlJobRepository.save(job);
```
- **Why this exists:** Normal scans enforce a 60-second cooldown period. For demo evaluation, waiting 60 seconds between clicks degrades the demonstration. Enqueueing directly allows the crawler to pick up the job immediately, while the global Bucket4j rate limiter guards against flooding.

---

### 2. `backend/src/main/java/com/marketscout/crawl/ConfirmationPolicy.java`
This policy decouples the confirmation delay logic from hardcoded constants.

```java
// Block 1: Tenancy-Aware Delay Resolution
public int getDelayMinutes(UUID workspaceId) {
    if (workspaceId == null) {
        return defaultDelayMinutes;
    }
    boolean isDemo = workspaceRepository.findById(workspaceId)
            .map(Workspace::isDemo)
            .orElse(false);
    if (isDemo) {
        return 0; // Immediate confirmation for demo workspaces
    }
    return defaultDelayMinutes;
}
```
- **Why this exists:** In production, anti-noise guarantees require that `HIGH` severity price changes wait for a second confirmation crawl after 15 minutes (`CONFIRM_DELAY_MINUTES`). However, an executive viewing a live demo cannot wait 15 minutes to verify the price drop. `ConfirmationPolicy` returns `0` minutes when `isDemo` is true, instructing `CrawlOrchestrator` to confirm the change immediately during the same run.

---

### 3. `backend/src/main/java/com/marketscout/demo/DemoSeeder.java`
This service creates all initial baseline data using JPA entities.

```java
// Block 1: Workspace and Read-Only User Setup
Workspace ws = workspaceRepository.findByName(DEMO_WORKSPACE_NAME)
        .orElseGet(() -> workspaceRepository.save(new Workspace(DEMO_WORKSPACE_NAME, true)));
ws.setDemo(true);
ws.setDailyScanLimit(50);
ws.setDailyLlmCallLimit(100);
ws = workspaceRepository.save(ws);

if (userRepository.findByEmailIgnoreCase(DEMO_USER_EMAIL).isEmpty()) {
    User demoUser = new User();
    demoUser.setWorkspaceId(ws.getId());
    demoUser.setEmail(DEMO_USER_EMAIL);
    demoUser.setFullName("Demo Viewer");
    demoUser.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
    demoUser.setRole("VIEWER");
    userRepository.save(demoUser);
}
```
- **Why this exists:** The demo user password hash is set to a random, unguessable UUID encoded with Argon2id/BCrypt. Nobody can log in via username/password; access is granted exclusively through `POST /api/v1/auth/demo` when `DEMO_ENABLED=true`.

```java
// Block 2: 6 Months of Baseline Snapshots & BigDecimal Price Points
for (int m = 6; m >= 0; m--) {
    Instant time = now.minus(m * 30L, ChronoUnit.DAYS);
    BigDecimal growthPrice = m >= 3 ? new BigDecimal("25.0000") : new BigDecimal("29.0000");

    List<PlanTier> tiers = List.of(
        new PlanTier("Starter", BigDecimal.ZERO, null, PricingModel.FREE, "Free", List.of(...)),
        new PlanTier("Growth", growthPrice, null, PricingModel.FLAT, "$29/mo", List.of(...)),
        ...
    );

    // Creates snapshot and persists exact BigDecimal PricePoint rows
    PricePoint pp = new PricePoint();
    pp.setMonthlyPrice(t.monthlyPrice());
    ...
}
```
- **Why this exists:** Powers the side-by-side pricing matrix and the 6-month historical trend line chart immediately upon login. All numbers use `BigDecimal` and `NUMERIC(14,4)` in accordance with Rule **A6**, ensuring zero floating-point rounding issues.

---

## 3. Explain-It-Back Questions & Break-It-On-Purpose Verification

### Question 1: Why fictional competitor names?
**Answer:**
Using real corporate names (such as "Salesforce", "Datadog", or "HubSpot") in public demos, sample seed data, or screenshots introduces significant trademark, legal, and reputational risk. It could imply actual competitive intelligence scraping or endorsement. Using clearly synthetic, fictional names (*Acme Analytics*, *Nimbus CRM*, *Orbit Billing*) completely avoids legal exposure while demonstrating full realistic product capabilities.

### Question 2: What does demo budget protect?
**Answer:**
A publicly exposed SaaS demo is susceptible to malicious or runaway automated scripts triggering scans repeatedly. If left unrestricted, this would rapidly exhaust external LLM API quotas (e.g. Google Gemini or OpenAI credits) and cost money ("denial of wallet"). The demo budget caps total daily LLM extractions and scan operations, returning a friendly `429 Too Many Requests` problem detail once the threshold is reached.

---

### Break-It-On-Purpose Verification
- **Scenario:** A demo user attempts to invoke any standard mutating API endpoint (e.g. creating a competitor):
  ```http
  POST /api/v1/competitors
  Content-Type: application/json
  Cookie: ms_session=<demo_token>

  {
    "name": "Blocked Corp",
    "domain": "blocked.com"
  }
  ```
- **Result:**
  The server halts the request immediately at `WorkspaceWriteGuard` with `403 Forbidden`:
  ```json
  {
    "type": "urn:problem-type:forbidden",
    "title": "Forbidden",
    "status": 403,
    "detail": "Demo workspace is read-only.",
    "code": "FORBIDDEN"
  }
  ```
  The demo user cannot modify, add, or delete any resources, guaranteeing that demo environments cannot be vandalized.
