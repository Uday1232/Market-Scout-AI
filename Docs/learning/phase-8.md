# Phase 8: Competitor, Scan, and Read APIs — Learning Walkthrough

## 1. Overview & Mechanics
Phase 8 implements the competitor configuration, async scan triggers, dashboard analytics, change feed, and review workflow in MarketScout AI under packages `com.marketscout.competitor`, `com.marketscout.crawl`, `com.marketscout.dashboard`, and `com.marketscout.change`.

The implementation adheres strictly to the architectural constraints:
- **Rule S3 (Tenant Isolation):** Every endpoint scopes data by `user.workspaceId()` obtained exclusively from the authenticated principal. Foreign or nonexistent IDs return `404 Not Found`.
- **Rule A8 (Clean Architecture & DTOs):** Zero entities leave the persistence layer. All controller inputs and outputs are immutable Java records.
- **Rule A9 (Zero N+1 Queries):** All list and dashboard endpoints execute in a constant number of SQL statements regardless of whether the workspace holds 5 or 500 rows.
- **Rule S9 (Audit Logging):** Every mutating endpoint records structured events in `audit_log`.

---

### The Core Systems

1. **Competitor & Monitored URL Management (`CompetitorService` & `CompetitorController`):**
   - Restricted to `ADMIN` users (`@PreAuthorize("hasRole('ADMIN')")`). Mutating attempts by `VIEWER` or demo workspace users return `403 Forbidden`.
   - **Workspace Limits:** Strictly limits each workspace to a maximum of 10 competitors and 20 URLs. Exceeding limits returns `422 Unprocessable Entity` (`LIMIT_EXCEEDED`).
   - **Uniqueness:** Rejects duplicate `(workspace_id, domain)` and duplicate `(competitor_id, url)`.
   - **SSRF & DNS Guard:** When registering a URL, `UrlPolicy` validates schema, port (80 or 443 only), and blocks private IP literals. The host is then resolved through `ValidatingDnsResolver`. Unresolvable hosts or addresses in private/banned CIDRs return `422 URL_BLOCKED`.
   - **Domain Consistency:** Enforces that the URL host must strictly equal the competitor's registered domain or be a subdomain of it (`urlHost.equals(compDomain) || urlHost.endsWith("." + compDomain)`). Cross-domain hijacking attempts return `422 URL_BLOCKED`.
   - **Cascading Deletion:** Deleting a competitor cascades to all associated URLs, crawl jobs, snapshots, price points, and change events.

2. **Async Scan Triggers & Status (`ManualScanService` & `ScanController`):**
   - `POST /api/v1/urls/{id}/scan` triggers on-demand crawls (`ADMIN` only). Returns `202 Accepted` with a `JobResponse` DTO.
   - **Idempotency:** If an active job (`QUEUED` or `RUNNING`) already exists for the URL, the service returns that job instead of enqueuing duplicates.
   - **Cooldown Guard:** Rejects requests within 60 seconds of the URL's last crawl, returning `429 Too Many Requests` (`SCAN_COOLDOWN`) with `Retry-After: 60`.
   - **Daily Quota Guard:** Checks `UsageService.tryConsumeScan(workspaceId)` against the workspace's `daily_scan_limit`. Violations return `429 Too Many Requests` (`LIMIT_EXCEEDED`) with `Retry-After: 86400`.
   - `GET /api/v1/jobs/{id}` returns the job state (`QUEUED`, `RUNNING`, `DONE`, `FAILED`) joined with the resulting `urlStatus`.

3. **High-Performance Single-Query Read APIs (Rule A9):**
   - `GET /api/v1/competitors`: Fetches competitors and their monitored URLs in a **single SQL query** using `LEFT JOIN monitored_urls` ordered by `(competitor_id, url_id)`, grouping the result into nested DTOs in Java.
   - `GET /api/v1/dashboard/summary`: Executes **one aggregate SQL query** computing 6 key performance indicators:
     - `monitoredUrls`: Count of active URLs.
     - `competitors`: Count of competitors.
     - `confirmedHighChanges`: Count of `HIGH` confirmed changes in the last 30 days.
     - `needsReview`: Count of events in `NEEDS_REVIEW` state.
     - `crawlsThisMonth`: Crawl jobs completed within the current calendar month.
     - `unchangedCrawls`: Completed jobs minus newly created crawl snapshots this month.
   - `GET /api/v1/dashboard/pricing-matrix`: Fetches the latest pricing matrix across all competitors in **one SQL query** using PostgreSQL `LEFT JOIN LATERAL` to join `monitored_urls.baseline_snapshot_id` to `price_points` and attach the latest confirmed change per URL without loading markdown blobs or snapshot payloads.
   - `GET /api/v1/dashboard/price-trends?rank=ENTRY|MID|TOP&months=6`: Fetches historical `price_points` for the tenant within the month window in **one query**, then deterministically calculates step-shaped trend lines in Java (where `ENTRY` is tier rank 1, `TOP` is the highest rank, and `MID` is the median rank when $\ge 3$ ranked tiers exist).

4. **Change Feed & Keyset Cursor Pagination (`ChangeEventService`):**
   - `GET /api/v1/change-events`: Filters by severity, state (defaulting to `CONFIRMED` and `NEEDS_REVIEW`), unread flag, and limit (default 20, max 50).
   - **Keyset Pagination:** Uses an opaque URL-safe base64 cursor encoding `(detected_at, id)`. Keyset filtering `WHERE (detected_at < ? OR (detected_at = ? AND id < ?))` guarantees stable $O(1)$ database execution without query degradation. Feed projections strictly omit the bulky `diff_payload`.
   - `GET /api/v1/change-events/{id}`: Returns the full change event detail including parsed `diff_payload`, snapshot timestamps, competitor name, and URL.
   - `PATCH /api/v1/change-events/{id}/read`: Marks an event as read. Blocked for demo workspace users (`403 Forbidden`).

5. **Review Workflow State Machine (`ChangeEventService.reviewEvent`):**
   - `POST /api/v1/change-events/{id}/review` accepts `{ "decision": "ACCEPT" | "DISMISS" }` (`ADMIN` only).
   - **Pre-Conditions:**
     - The event must be in `NEEDS_REVIEW` state. Re-reviewing an already resolved event returns `409 Conflict` (`STALE_EVENT`).
     - Stale baseline check: `monitored_urls.baseline_snapshot_id` must still equal `change_events.previous_snapshot_id`. If another process advanced the baseline in the meantime, the review fails with `409 Conflict` (`STALE_EVENT`).
   - **On `ACCEPT` (atomic transaction):**
     1. Advances `monitored_urls.baseline_snapshot_id` to `change_events.current_snapshot_id`.
     2. Sets `monitored_urls.status` to `SUCCESS`.
     3. Parses current snapshot tiers, normalizes them via `TierNormalizer`, and writes new `price_points` rows.
     4. Updates change event state to `CONFIRMED`, setting `confirmed_at`, `reviewed_by`, and `reviewed_at`.
     5. Enqueues outbound alert notifications into `alert_outbox`.
     6. Records an audit log entry.
   - **On `DISMISS` (atomic transaction):**
     1. Updates change event state to `DISMISSED`.
     2. Stores the rejected snapshot's content hash into `monitored_urls.dismissed_content_hash`.
     3. Restores `monitored_urls.status` to `SUCCESS`.
     4. Records an audit log entry.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `CompetitorService.java`
**Why it is risky:** It is the front door for introducing external domains and URLs into the system. Any flaw in host validation, SSRF checks, or limit enforcement could permit internal network scanning, cross-tenant resource exhaustion, or domain spoofing.

```java
// Block A: Domain normalization and workspace competitor limit enforcement
String domain = request.domain().toLowerCase(Locale.ROOT).trim();
if (domain.startsWith("http://") || domain.startsWith("https://")) {
    domain = domain.replaceFirst("^https?://", "");
}
if (domain.contains("/")) {
    domain = domain.substring(0, domain.indexOf('/'));
}

long count = competitorRepository.countByWorkspaceId(workspaceId);
if (count >= MAX_COMPETITORS_PER_WORKSPACE) {
    throw new LimitExceededException("Competitor limit reached (maximum 10 per workspace)");
}
```
*Explanation:* Users often paste full URLs (`https://competitor.com/pricing`) into the domain field. This block extracts the pure hostname and strips schemes and paths. It then enforces the workspace limit before querying for duplicates.

```java
// Block B: URL validation and SSRF / DNS rebinding defense
UrlPolicy.ValidatedUrl validated = urlPolicy.validate(request.url());
try {
    validatingDnsResolver.resolve(validated.host());
} catch (UnknownHostException e) {
    throw new UrlBlockedException("Unable to resolve host: " + validated.host());
}
```
*Explanation:* URL registration does not blindly accept arbitrary strings. `UrlPolicy` rejects non-HTTP/HTTPS schemes, non-standard ports, and IP literals. `ValidatingDnsResolver` resolves the host at creation time to ensure it does not point to internal loopback, link-local, or cloud metadata endpoints (`169.254.169.254`).

```java
// Block C: Strict domain alignment check
String compDomain = competitor.getDomain().toLowerCase(Locale.ROOT).trim();
String urlHost = validated.host().toLowerCase(Locale.ROOT).trim();
if (!urlHost.equals(compDomain) && !urlHost.endsWith("." + compDomain)) {
    throw new UrlBlockedException("URL host [" + urlHost + "] does not match competitor domain [" + compDomain + "]");
}
```
*Explanation:* A user registered with competitor "stripe.com" must not be allowed to register `https://evil-hacker.com/pricing` under that competitor's name. This check ensures the URL host matches the competitor domain or is a valid subdomain (e.g. `billing.stripe.com`).

```java
// Block D: Single SQL query for competitors and URLs (Rule A9)
String sql = """
    SELECT c.id AS comp_id, c.name AS comp_name, c.domain AS comp_domain, c.created_at AS comp_created_at,
           u.id AS url_id, u.url AS url_url, u.page_type AS url_page_type, u.scan_frequency AS url_frequency,
           u.is_active AS url_active, u.status AS url_status, u.last_crawled_at AS url_last_crawled_at,
           u.next_scan_at AS url_next_scan_at, u.created_at AS url_created_at
    FROM competitors c
    LEFT JOIN monitored_urls u ON u.competitor_id = c.id AND u.workspace_id = c.workspace_id
    WHERE c.workspace_id = ?
    ORDER BY c.created_at DESC, c.id, u.created_at ASC
""";
```
*Explanation:* Eliminates N+1 queries. Rather than issuing one query for competitors and then N separate queries for each competitor's URLs, a single `LEFT JOIN` retrieves the entire hierarchy in one database round-trip.

---

### 2. `DashboardService.java`
**Why it is risky:** Dashboard endpoints power executive decision-making and are hit on every page load. Inefficient joins or in-memory operations across millions of historical snapshots would cause database connection exhaustion and latency spikes.

```java
// Block A: Single-query KPI summary with calendar boundary awareness
String sql = """
    SELECT
        (SELECT COUNT(*) FROM monitored_urls WHERE workspace_id = ? AND is_active = TRUE) AS monitored_urls,
        (SELECT COUNT(*) FROM competitors WHERE workspace_id = ?) AS competitors,
        (SELECT COUNT(*) FROM change_events WHERE workspace_id = ? AND severity = 'HIGH' AND state = 'CONFIRMED' AND detected_at >= NOW() - INTERVAL '30 days') AS high_changes,
        (SELECT COUNT(*) FROM change_events WHERE workspace_id = ? AND state = 'NEEDS_REVIEW') AS needs_review,
        (SELECT COUNT(*) FROM crawl_jobs WHERE workspace_id = ? AND status = 'DONE' AND run_at >= date_trunc('month', NOW())) AS crawls_this_month,
        (SELECT GREATEST(0,
            (SELECT COUNT(*) FROM crawl_jobs WHERE workspace_id = ? AND status = 'DONE' AND run_at >= date_trunc('month', NOW())) -
            (SELECT COUNT(*) FROM crawl_snapshots WHERE workspace_id = ? AND crawled_at >= date_trunc('month', NOW()))
        )) AS unchanged_crawls
""";
```
*Explanation:* Computes the entire workspace dashboard summary in a single SQL round-trip. Unchanged crawls are computed mathematically as completed crawl jobs this month minus newly stored snapshots this month, avoiding expensive full-table scans.

```java
// Block B: Single-query pricing matrix via LEFT JOIN LATERAL
String sql = """
    SELECT c.id AS comp_id, c.name AS comp_name, c.domain AS comp_domain,
           pp.tier_key, pp.tier_name, pp.tier_rank, pp.monthly_price, pp.annual_monthly_price,
           pp.currency, pp.pricing_model, pp.price_text, pp.recorded_at,
           lc.latest_change_id, lc.latest_severity, lc.latest_summary, lc.latest_detected_at
    FROM competitors c
    JOIN monitored_urls u ON u.competitor_id = c.id AND u.workspace_id = c.workspace_id
    LEFT JOIN price_points pp ON pp.snapshot_id = u.baseline_snapshot_id AND pp.workspace_id = c.workspace_id
    LEFT JOIN LATERAL (
        SELECT ce.id AS latest_change_id, ce.severity AS latest_severity,
               ce.summary_text AS latest_summary, ce.detected_at AS latest_detected_at
        FROM change_events ce
        WHERE ce.monitored_url_id = u.id AND ce.workspace_id = c.workspace_id AND ce.state = 'CONFIRMED'
        ORDER BY ce.detected_at DESC
        LIMIT 1
    ) lc ON TRUE
    WHERE c.workspace_id = ?
    ORDER BY c.name, pp.tier_rank ASC
""";
```
*Explanation:* Evaluates the current pricing landscape per competitor tier and joins the latest confirmed change event per URL using PostgreSQL's `LEFT JOIN LATERAL`. It avoids loading snapshots, HTML, or raw markdown, returning only lightweight scalar pricing points.

```java
// Block C: Step-shaped trend series calculation in Java
Map<UUID, List<PricePoint>> compPoints = ...;
for (var entry : compPoints.entrySet()) {
    List<PricePoint> points = entry.getValue();
    // Deterministic tier rank selection: ENTRY = 1, TOP = max, MID = median
    Short targetRank = determineTargetRank(points, rank);
    List<PricePoint> filtered = points.stream()
            .filter(p -> p.getTierRank() != null && p.getTierRank().equals(targetRank))
            .sorted(Comparator.comparing(PricePoint::getRecordedAt))
            .toList();
    // Step-curve coordinate projection
    List<PriceTrendPoint> stepPoints = buildStepSeries(filtered);
    seriesList.add(new CompetitorTrendSeries(comp.getId(), comp.getName(), currency, stepPoints));
}
```
*Explanation:* Instead of running complex SQL window functions that vary across database dialects, historical price points bounded by the month window are loaded in one indexed query (`idx_pp_workspace_time`) and transformed into step-shaped graph series in pure Java memory.

---

### 3. `ChangeEventService.java`
**Why it is risky:** Manages the mission-critical human review workflow, cursor pagination parsing, and the atomic baseline snapshot advancement. A concurrency bug or validation error could corrupt baseline snapshots, result in stale reviews, or leak change events across tenants.

```java
// Block A: Secure keyset cursor decoding and query construction
if (cursor != null && !cursor.isBlank()) {
    try {
        String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        String[] parts = decoded.split("\\|");
        if (parts.length != 2) throw new InvalidCursorException("Malformed cursor");
        cursorTime = Instant.parse(parts[0]);
        cursorId = UUID.fromString(parts[1]);
    } catch (Exception e) {
        throw new InvalidCursorException("Invalid pagination cursor: " + e.getMessage());
    }
}
// SQL binding ensuring tenant isolation
sql.append(" WHERE ce.workspace_id = ?");
if (cursorTime != null && cursorId != null) {
    sql.append(" AND (ce.detected_at < ? OR (ce.detected_at = ? AND ce.id < ?))");
    params.add(Timestamp.from(cursorTime));
    params.add(Timestamp.from(cursorTime));
    params.add(cursorId);
}
```
*Explanation:* Decodes the opaque base64 cursor strictly into `(Instant, UUID)`. If tampered with, it rejects with `400 Bad Request`. Because `ce.workspace_id = ?` is always the leading predicate, forged UUIDs from other tenants cannot alter the query scope or leak cross-tenant rows.

```java
// Block B: Concurrency and stale baseline protection in review workflow
if (!"NEEDS_REVIEW".equals(event.getState())) {
    throw new StaleEventException("Event is not in NEEDS_REVIEW state: " + event.getState());
}
if (!Objects.equals(url.getBaselineSnapshotId(), event.getPreviousSnapshotId())) {
    throw new StaleEventException("Baseline snapshot has changed since event was detected");
}
```
*Explanation:* Protects against race conditions. If an admin reviews an event while another background crawl or review advances the URL's baseline snapshot, accepting this event would overwrite the newer baseline. The check ensures the event is still actionable and the baseline has not diverged, throwing `409 Conflict` (`STALE_EVENT`) on mismatch.

```java
// Block C: Atomic baseline advancement and price point materialization
if ("ACCEPT".equals(decision)) {
    url.setBaselineSnapshotId(event.getCurrentSnapshotId());
    url.setStatus("SUCCESS");
    monitoredUrlRepository.save(url);

    PricingSnapshot pricingSnapshot = objectMapper.readValue(currentSnap.getExtractedData(), PricingSnapshot.class);
    NormalizedSnapshot normalized = tierNormalizer.normalize(pricingSnapshot);
    if (normalized != null && normalized.tiers() != null) {
        List<PricePoint> pricePoints = buildPricePoints(normalized, currentSnap, url, workspaceId, now);
        pricePointRepository.saveAll(pricePoints);
    }
    event.setState("CONFIRMED");
    event.setConfirmedAt(now);
    event.setReviewedBy(caller.userId());
    event.setReviewedAt(now);
    changeEventRepository.save(event);

    alertOutbox.enqueue(event);
    auditLogger.log(workspaceId, caller.userId(), "CHANGE_EVENT_ACCEPT", "CHANGE_EVENT", event.getId().toString(), ip, ...);
}
```
*Explanation:* Under a single database transaction, accepting an event moves the baseline forward, normalizes the snapshot's pricing tiers into queryable `price_points` records, confirms the change event, enqueues the alert outbox notification, and records an immutable audit log entry.

---

## 3. Explain-It-Back Questions (Section 11.1)

### Q1: Why cursor pagination over `OFFSET`?
**Answer:**
`OFFSET` pagination (`LIMIT 20 OFFSET 1000`) has two severe flaws in high-integrity production systems:
1. **Performance Degradation ($O(N)$ vs $O(1)$):**
   - With `OFFSET 10,000`, the database engine must scan and sort all 10,020 rows, then discard the first 10,000 before returning the remaining 20. As the table grows, query latency increases linearly, consuming significant CPU, memory, and buffer pool pages.
   - With keyset cursor pagination (`WHERE (detected_at < :time OR (detected_at = :time AND id < :id)) ORDER BY detected_at DESC, id DESC LIMIT 20`), PostgreSQL traverses the B-Tree index (`idx_changes_feed`) directly to the seek target in $O(\log N)$ and reads exactly 20 index entries in $O(1)$ time, regardless of whether there are 100 rows or 10,000,000 rows.
2. **Missing and Duplicate Rows Under Active Writes (Page Drift):**
   - With `OFFSET`, if a new change event is inserted while a user is navigating between Page 1 and Page 2, all existing rows shift down by one position. The user reading Page 2 sees the last item from Page 1 again.
   - Keyset cursor pagination anchors pagination to an immutable point in time and key `(detected_at, id)`. New incoming events appear above the cursor and do not shift or distort the window of rows the user is currently viewing.

### Q2: Why must URL host match competitor domain?
**Answer:**
Enforcing that the monitored URL host matches the competitor domain (`urlHost.equals(compDomain) || urlHost.endsWith("." + compDomain)`) prevents critical security and data integrity vulnerabilities:
1. **SSRF & Blind Ingestion Attacks:**
   - Without domain enforcement, a user could create a competitor named "Acme" with domain `acme.com`, but configure a monitored URL pointing to `http://internal-service.local/status` or `https://attacker-controlled-site.com`. The crawler would then fetch arbitrary pages under the guise of monitoring Acme.
2. **Cross-Tenant Competitor Hijacking:**
   - If User A creates "Acme" with domain `acme.com` and User B registers URLs for `acme.com` under an unrelated competitor entry "Beta", reports, pricing matrices, and alerts would associate prices and notifications with the wrong organization.
3. **Phishing & Brand Confusion:**
   - In alert notifications (Slack/Discord) and executive dashboards, alerts are labeled with the competitor's registered name. If a competitor named "Salesforce" monitored `https://phishing-domain.com`, executive alerts would display official Salesforce branding for content from an untrusted origin.

---

## 4. Break-It-on-Purpose Check

### The Experiment
- **Test:** Introduce an N+1 query vulnerability into a list endpoint:
  ```java
  // Vulnerable implementation in CompetitorService:
  List<Competitor> comps = competitorRepository.findByWorkspaceId(workspaceId);
  for (Competitor c : comps) {
      // Per-row query: N additional queries!
      List<MonitoredUrl> urls = monitoredUrlRepository.findByCompetitorId(c.getId());
      ...
  }
  ```
- **Expected Failure:**
  - `Phase8QueryCountIntegrationTest` proxies the JDBC `DataSource` and statement execution.
  - With 5 competitors, the endpoint would execute $1 + 5 = 6$ SQL queries.
  - With 500 competitors, the endpoint would execute $1 + 500 = 501$ SQL queries.
  - `Phase8QueryCountIntegrationTest.queryCountCompetitors` asserts:
    `assertThat(count500).isEqualTo(count5);`
  - The test fails immediately with:
    `expected: 6, actual: 501`.

### Production Safeguard
In MarketScout AI, every read endpoint (`/competitors`, `/dashboard/summary`, `/dashboard/pricing-matrix`, `/dashboard/price-trends`, `/change-events`) executes in a single, constant number of SQL queries regardless of dataset size:
- `CompetitorService.getCompetitorsWithUrls`: 1 query (`LEFT JOIN monitored_urls`).
- `DashboardService.getSummary`: 1 query (aggregate scalar query).
- `DashboardService.getPricingMatrix`: 1 query (`LEFT JOIN LATERAL`).
- `DashboardService.getPriceTrends`: 1 query (`WHERE workspace_id = ? AND recorded_at >= ?`).
- `ChangeEventService.getFeed`: 1 query (keyset cursor query).

The test suite validates that 5 rows vs 500 rows produce the exact same query count, enforcing Rule A9 systematically.
