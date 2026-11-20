# Phase 6: Orchestration, Queue, Scheduler, Budgets, and Confirmation — Learning Walkthrough

## 1. Overview & Mechanics
Phase 6 connects the components built in Phases 1 through 5 into an autonomous, scalable, and resilient background crawling and diffing engine in packages `com.marketscout.crawl` and `com.marketscout.change`.

Per **Rule A3**, MarketScout AI eliminates external queue dependencies like Redis, RabbitMQ, or Kafka. The entire distributed asynchronous queue is powered directly by PostgreSQL via `crawl_jobs` and row-level locking with `FOR UPDATE SKIP LOCKED`.

### The Core Systems
1. **Queue & Worker Architecture (`JobRepository` & `CrawlWorker`):**
   - High-throughput virtual thread polling workers query `crawl_jobs` every 2 seconds with randomized jitter.
   - Workers claim jobs atomically with PostgreSQL `SELECT ... FOR UPDATE SKIP LOCKED` where `status = 'QUEUED'` and `run_at <= :now`.
   - Each claimed job transitions atomically to `status = 'RUNNING'`, increments `attempts`, and records `locked_by` (worker instance ID) and `locked_at`.
   - Transient failures (`FETCH_FAILED`, timeouts, LLM provider 5xx) retry with exponential backoff (1m, 4m, 15m) up to `max_attempts`.
   - Permanent errors (`BLOCKED_BY_WAF`, `DISALLOWED_BY_ROBOTS`, `URL_BLOCKED`, `BUDGET_EXCEEDED`) immediately terminate as `FAILED` without retrying.

2. **Cron Scheduler & Deadlock-Free Deduping (`DueUrlScheduler`):**
   - Runs every 60 seconds with `@Scheduled`.
   - Scans `monitored_urls` where `active = true` and `next_scan_at <= :now`.
   - Enqueues jobs using `INSERT ... ON CONFLICT DO NOTHING` against the partial unique index `uq_jobs_one_active_per_url (monitored_url_id) WHERE status IN ('QUEUED', 'RUNNING')`. This guarantees that even across multiple replicas or concurrent scheduler runs, duplicate scans are impossible.
   - Advances `next_scan_at` (`DAILY` + 24h, `WEEKLY` + 7d) with random jitter (up to 10 minutes) to eliminate herd effects.

3. **Crash Recovery (`StuckJobSweeper`):**
   - Runs every 60 seconds.
   - Scans for jobs stuck in `RUNNING` whose `locked_at` is older than 10 minutes (e.g. if a worker node died, the container was killed mid-scan, or an unhandled JVM crash occurred).
   - Requeues jobs (`status = 'QUEUED'`) if `attempts < max_attempts`, or marks them `FAILED` if exhausted.

4. **Rate Limiting & Manual Scan Cooldown (`ManualScanService`):**
   - Enforces a 60-second cooldown per URL to prevent rapid-fire manual scanning.
   - Enforces workspace daily scan quotas.
   - Idempotently returns existing active jobs (`QUEUED` or `RUNNING`) rather than throwing errors.

5. **Atomic Usage Budgets (`UsageService`):**
   - Tracks daily tenant quotas (`scans` and `llm_calls`) against `usage_daily` and tenant plan limits.
   - Enforces the system-wide global safety cap (`GLOBAL_LLM_DAILY_CAP`).
   - Implements `LlmBudget` atomically via single conditional SQL updates (`JdbcTemplate`), guaranteeing no race conditions under concurrent worker execution.

6. **End-to-End Orchestrator (`CrawlOrchestrator`):**
   - Executes the complete scan lifecycle: `UrlPolicy` validation -> `RobotsService` permissions -> `DomainRateLimiter` compliance -> `SafeHttpClient` fetch -> `ContentPipeline` normalization and hashing.
   - **Zero-Token Short-Circuit:** If the cleaned content SHA-256 hash matches `last_content_hash` or `dismissed_content_hash`, the run completes immediately as `UNCHANGED` with 0 LLM calls.
   - **Isolation Boundary:** All network requests and LLM extractions execute strictly **outside database transactions**.
   - **Atomic Persistence:** A single DB transaction persists the new snapshot, price points (when baseline advances), change event, updated URL state, and marks the job `DONE`.
   - If a `HIGH` severity change is detected with no anomalies, the event is marked `PENDING_CONFIRMATION` and a delayed `CONFIRMATION` job is scheduled.

7. **Confirmation Service (`ConfirmationService`):**
   - Executes confirmation re-scans after a configurable delay (default 10 minutes).
   - Re-fetches and hashes the live page.
   - **Hash Match with Pending:** If the new hash matches the pending snapshot's hash, the change is verified as real. The event transitions to `CONFIRMED`, `price_points` are written for the dashboard, baseline advances, and an alert is enqueued—all with **0 LLM calls**.
   - **Hash Match with Baseline:** The prior change was transient noise or an A/B test revert; the event is marked `DISCARDED`.
   - **Third Hash:** The page is fluctuating rapidly; the event is discarded and a fresh scan is scheduled.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `JobRepository.java`
* **Purpose:** Implements the zero-dependency distributed work queue over PostgreSQL using row-level locking.
* **Block-by-Block Walkthrough:**
  - **Query Structure (Lines 48–60):**
    ```sql
    SELECT id FROM crawl_jobs
    WHERE status = 'QUEUED' AND run_at <= ?
    ORDER BY run_at ASC, created_at ASC
    LIMIT 1
    FOR UPDATE SKIP LOCKED
    ```
    - `run_at <= ?`: Ensures scheduled delays and retry backoffs are respected.
    - `ORDER BY run_at ASC, created_at ASC`: Provides FIFO scheduling priority.
    - `LIMIT 1 FOR UPDATE SKIP LOCKED`: Inspects rows matching the predicate; skips any row already locked by another concurrent transaction, and locks the first available unlocked row.
  - **Transactional Claim (Lines 37–78):**
    - `@Transactional`: Locks the row for the duration of the method.
    - Claims the ID, fetches the entity, sets `status = 'RUNNING'`, increments `attempts`, sets `locked_by = instanceId` and `locked_at = now`.
    - Commits and releases the lock, returning the claimed entity to the caller.
* **Why it matters:** Standard `SELECT ... FOR UPDATE` causes concurrent workers to block and queue up behind each other, risking deadlocks and thread pool starvation. `SKIP LOCKED` allows dozens of virtual threads across multiple nodes to claim separate work concurrently without blocking or claiming duplicates.

### 2. `CrawlOrchestrator.java`
* **Purpose:** Orchestrates the multi-stage crawl lifecycle while strictly isolating network/LLM I/O from database transactions.
* **Block-by-Block Walkthrough:**
  - **Pre-Transaction Execution (Lines 80–190):**
    - Validates URL policy and SSRF restrictions (`UrlPolicy`).
    - Respects `robots.txt` (`RobotsService`).
    - Enforces host-based politeness (`DomainRateLimiter`).
    - Fetches HTML via `SafeHttpClient`.
    - Sanitizes and extracts content via `ContentPipeline`.
    - Computes content SHA-256 hash.
    - Checks hash against `last_content_hash` and `dismissed_content_hash`. If identical, short-circuits with 0 LLM calls.
    - Invokes `PricingExtractor.extract(...)` with thread-local tenant budget tracking.
    - Evaluates candidate against baseline via `PricingDiffService`.
  - **In-Transaction Persistence (`saveCrawlResult`, Lines 195–285):**
    - Marked with `@Transactional`.
    - Saves `CrawlSnapshot`.
    - If baseline snapshot is null (initial crawl), writes `PricePoint` records and advances `baselineSnapshotId` with no change event.
    - If change detected, writes `ChangeEvent` (`NEEDS_REVIEW`, `PENDING_CONFIRMATION`, or `CONFIRMED`).
    - Flushes current job to `status = 'DONE'` using `saveAndFlush(job)` before scheduling any new `CONFIRMATION` job to avoid violating the partial unique index `uq_jobs_one_active_per_url`.
    - Updates URL metadata (`last_content_hash`, `last_crawled_at`, failure counts).
  - **Error Handling & Guarantees (Lines 290–335):**
    - Maps exceptions into typed error codes (`URL_BLOCKED`, `DISALLOWED_BY_ROBOTS`, `BLOCKED_BY_WAF`, `FETCH_FAILED`, `EXTRACTION_FAILED`, `BUDGET_EXCEEDED`).
    - Per **Rule 7.4**, `last_content_hash` is **never updated on failure**, ensuring subsequent runs retry extraction against fresh content.
* **Why it matters:** If network calls or LLM requests were executed inside an `@Transactional` method, a slow external server (or a 60-second LLM timeout) would hold a PostgreSQL connection pool slot open, starving the application and causing connection pool exhaustion under load.

### 3. `ConfirmationService.java`
* **Purpose:** Validates `HIGH` severity changes with a delayed re-crawl to eliminate false positives from transient site deploys and A/B test flicker without consuming LLM budget.
* **Block-by-Block Walkthrough:**
  - **Re-fetch Phase (Lines 45–75):**
    - Runs outside transaction.
    - Re-fetches the URL via `SafeHttpClient` and processes content via `ContentPipeline`.
    - Obtains `newContentHash`.
  - **Zero-LLM Verification (Lines 77–125):**
    - Runs inside `@Transactional`.
    - **Case 1 (`newContentHash.equals(pendingSnapshot.getContentHash())`):**
      The change has persisted across time. Marks event `CONFIRMED`, writes `PricePoint` records for each normalized tier, advances URL's `baselineSnapshotId`, and enqueues an alert to the outbox. Consumes **0 LLM tokens**.
    - **Case 2 (`newContentHash.equals(baselineSnapshot.getContentHash())`):**
      The page reverted back to the baseline. Marks event `DISCARDED`.
    - **Case 3 (Third hash):**
      The page changed to an entirely different layout or price point. Discards the pending event and flags the URL for a fresh crawl.
    - Flushes the confirmation job to `DONE`.
* **Why it matters:** Re-running an LLM on confirmation would double extraction costs and risk non-deterministic LLM disagreements. By comparing deterministic SHA-256 hashes of cleaned content, confirmation is instant, robust, and costs \$0.00.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q1: Walk through `SKIP LOCKED`. What does it do, and why is it superior to application-level locking?
**Answer:**
`SELECT ... FOR UPDATE SKIP LOCKED` is a PostgreSQL concurrency control feature. When multiple worker threads execute the claim query simultaneously:
1. `FOR UPDATE` attempts to place an exclusive write lock on the rows matching the filter (`status = 'QUEUED' AND run_at <= now()`).
2. Without `SKIP LOCKED`, concurrent transactions encountering an already-locked row will block and wait until the locking transaction commits or rolls back, causing serial bottlenecks and deadlocks.
3. With `SKIP LOCKED`, PostgreSQL silently ignores any rows currently locked by other transactions and immediately locks the next matching unlocked row.

This is vastly superior to application-level locking (e.g. synchronized methods or optimistic lock retries) because:
- It coordinates across multiple distinct application servers/containers without external coordination software like Redis or Zookeeper.
- It is completely lock-free for the application: workers never wait on each other; they either claim a job in microseconds or get an empty result if the queue is empty.
- If a worker crashes while holding a lock, PostgreSQL automatically releases the row lock when the TCP connection closes.

### Q2: What happens if the process is killed (`kill -9`) mid-job?
**Answer:**
When the process is forcefully terminated:
1. PostgreSQL immediately detects the severed database connection, aborts the active transaction, and releases any row locks held by the worker.
2. The job row that was being processed remains in `crawl_jobs` with `status = 'RUNNING'`, along with its `locked_by` instance identifier and `locked_at` timestamp.
3. Within 60 seconds, the background `StuckJobSweeper` runs. It queries for jobs where `status = 'RUNNING'` and `locked_at < NOW() - INTERVAL '10 minutes'`.
4. The sweeper detects that the job has been abandoned:
   - If `attempts < max_attempts`, it resets `status = 'QUEUED'`, clears `locked_by`, and sets `run_at = NOW()`, allowing an active worker to pick it up and retry.
   - If `attempts >= max_attempts`, it transitions the job to `status = 'FAILED'` with `last_error_code = 'TIMEOUT_EXCEEDED'`.
No jobs are permanently lost or indefinitely frozen.

### Q3: Why must LLM calls stay strictly outside database transactions?
**Answer:**
Database connection pools (e.g. HikariCP) are finite, high-value resources (typically configured for 10–30 connections). When a database transaction is opened (`@Transactional`), a dedicated JDBC connection is acquired and held until the transaction commits or rolls back.
- An LLM API call involves external network latency, prompt serialization, and LLM inference generation, which commonly takes between 3 to 30 seconds (with timeouts up to 60 seconds).
- If LLM calls occurred inside database transactions, a handful of concurrent crawl jobs waiting on Gemini or Ollama would lock up all available database connections in the pool.
- Any subsequent user web requests (login, dashboard loading, health checks) would be starved of connections and fail with `ConnectionTimeoutException`.

By executing all network and LLM calls outside transactions and only opening a transaction for the brief milliseconds needed to commit the snapshot, event, price points, and status update, database connection hold time is minimized to <5 milliseconds per scan.

---

## 4. Break-It-on-Purpose Check
- **Experiment:** Simulate a worker being killed mid-job:
  - Insert a job with `status = 'RUNNING'`, `locked_at = NOW() - 11 minutes`, and `attempts = 1`.
  - Trigger `StuckJobSweeper.sweepStuckJobs()`.
  - **Observed Result:** The sweeper identifies the expired lock, resets `status` to `QUEUED`, clears `locked_by`, and sets `run_at` to the current instant.
  - In `StuckJobSweeperIntegrationTest.stuckRunningJob_resetToQueued_whenAttemptsRemain`, this exact scenario is verified and passes cleanly.
- **Concurrency & Idempotency Proof:**
  - In `JobRepositoryIntegrationTest.twentyJobsFourWorkersClaimedExactlyOnce`, 20 queued jobs are processed concurrently by 4 worker threads. Exactly 20 distinct jobs are claimed, zero duplicates occur, and zero race conditions are triggered.
  - In `DueUrlSchedulerIntegrationTest.concurrentSchedulerRuns_doNotCreateDuplicateJobs`, multiple scheduler executions concurrently target due URLs, and the PostgreSQL partial unique index `uq_jobs_one_active_per_url` prevents any duplicate active jobs.
