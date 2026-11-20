# Phase 1: Database Schema, JPA Persistence, and Mock Competitor — Learning Walkthrough

## 1. Overview & Mechanics
Phase 1 establishes the persistence foundation and realistic external target environment for MarketScout AI:

- **Database Schema & Migrations (Part A):** Implemented Flyway migration `V1__init_schema.sql` defining 12 relational tables across all 8 bounded contexts. Built strict PostgreSQL domain constraints: enum CHECK constraints, partial unique index `uq_jobs_one_active_per_url`, cascading foreign keys, and `NUMERIC(14,4)` precision for currency (Rule A6).
- **JPA Persistence & Tenant Isolation:** Implemented 13 JPA entities and corresponding Spring Data repositories. Enforced Rule S3: every repository method that reads or writes tenant data explicitly requires `workspaceId`. Bound fixed-width database columns (`bpchar`) to Hibernate types via `@JdbcTypeCode(SqlTypes.CHAR)` to satisfy `spring.jpa.hibernate.ddl-auto=validate`.
- **Testcontainers Integration Verification:** Validated schema migration and database constraints against an isolated `postgres:16-alpine` container running inside Testcontainers, proving clean DDL application, CHECK constraint validation, partial unique index enforcement, and cascading deletions.
- **Mock Competitor Target (Part B):** Implemented an isolated Node 20 Express service (`mock-competitor`) running as a non-root user (`node`). Provides dynamic HTML pricing tables, `robots.txt` exclusion rules, and an authenticated control endpoint (`POST /__control/scenario`) protected by constant-time token comparison (`crypto.timingSafeEqual`) to simulate competitive shifts (price drops, feature alterations, prompt injections, WAF blocks, SSRF redirects, and latency).

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `V1__init_schema.sql`
* **Purpose:** Canonical DDL migration defining the complete relational database model.
* **Mechanism:**
  - Implements table structures for workspaces, users, sessions, competitors, monitored URLs, crawl jobs, crawl snapshots, daily usage, price points, change events, alert channels, alert deliveries, and audit logs.
  - Enforces database-level CHECK constraints for all enum types (e.g., `role`, `cadence`, `job_type`, `job_status`, `severity`, `status`, `channel_type`), rejecting invalid strings at the database boundary.
  - Implements a partial unique index:
    ```sql
    CREATE UNIQUE INDEX uq_jobs_one_active_per_url
        ON crawl_jobs (monitored_url_id)
        WHERE status IN ('QUEUED', 'RUNNING');
    ```
  - Configures `ON DELETE CASCADE` across foreign keys referencing `workspaces(id)` to guarantee total tenant data elimination upon workspace deletion.
* **Why it matters:** Ensures data integrity cannot be corrupted by application bugs, bypasses, or race conditions. Once applied, migration files are immutable (Rule A7).

### 2. `SchemaAndConstraintsIntegrationTest.java`
* **Purpose:** Validates production database semantics and Hibernate object-relational mappings against a real PostgreSQL 16 engine using Testcontainers.
* **Mechanism:**
  - Starts a disposable `postgres:16-alpine` container and binds dynamic JDBC credentials into the Spring environment via `@DynamicPropertySource`.
  - Runs full Flyway migrations and verifies Hibernate's schema validation (`ddl-auto=validate`) without schema drift.
  - Tests invalid enum inserts (e.g. `users.role = 'SUPERADMIN'`, `crawl_jobs.status = 'PENDING'`) using native SQL to confirm PostgreSQL rejects them with code `23514` (check constraint violation).
  - Tests concurrent job creation for the same `monitored_url_id`, verifying that inserting a second `QUEUED` or `RUNNING` job throws SQL code `23505` (unique constraint violation), but allows new jobs once earlier jobs transition to `DONE`.
  - Tests tenant data lifecycle by deleting a `Workspace` entity and asserting that associated users, competitors, monitored URLs, crawl snapshots, and audit logs are deleted via cascading foreign keys.
* **Why it matters:** Guarantees that production database behavior, constraints, and mappings match architectural guarantees before deploying code to live environments.

### 3. `mock-competitor/server.js`
* **Purpose:** Simulates target SaaS competitor websites and attack vectors for scraping, extraction, and SSRF testing.
* **Mechanism:**
  - Renders dynamic HTML pricing comparisons across Starter, Pro, Business, and Enterprise tiers.
  - Emits dynamic timestamps and copyright lines in footers to test pipeline content normalization and caching behavior.
  - Exposes `POST /__control/scenario` protected with an `X-Mock-Token` header. Header validation is executed using `crypto.timingSafeEqual` over SHA-256 digests:
    ```javascript
    function verifyToken(providedToken, expectedToken) {
      if (!providedToken || !expectedToken) return false;
      const h1 = crypto.createHash('sha256').update(String(providedToken)).digest();
      const h2 = crypto.createHash('sha256').update(String(expectedToken)).digest();
      return crypto.timingSafeEqual(h1, h2);
    }
    ```
  - Manages scenario states entirely in memory without reflecting untrusted input or executing dynamic code.
* **Why it matters:** Provides an isolated testbed for end-to-end extraction, diffing, and security defenses (such as blocking SSRF redirects to `169.254.169.254` and filtering hidden prompt injection vectors).

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q: Why is a partial unique index stronger than checking in Java?
**Answer:** A check in Java (such as `if (!jobRepository.existsByMonitoredUrlIdAndStatusIn(...)) { jobRepository.save(newJob); }`) suffers from a Time-of-Check to Time-of-Use (TOCTOU) race condition. In a concurrent environment (multiple threads or horizontally scaled backend instances), two worker threads can execute the check simultaneously. Both threads see zero active jobs, both evaluate the check as `true`, and both proceed to insert an active job. This results in duplicate concurrent crawls for the same URL, causing redundant LLM spending, rate limit exhaustion, and duplicate alerts.

A PostgreSQL partial unique index (`WHERE status IN ('QUEUED', 'RUNNING')`) enforces uniqueness inside the database engine during row insertion. Because the storage engine manages write locks on the index atomically, any subsequent transaction attempting to insert or update a second active job for that URL is immediately rejected with a unique key violation (`SQLState: 23505`), guaranteeing strict mutual exclusion regardless of application concurrency or cluster size.

### Break-It-on-Purpose Check
- **Experiment:** Attempting to insert two active (`QUEUED` or `RUNNING`) crawl jobs for the same `monitored_url_id` violates index `uq_jobs_one_active_per_url`.
- **Validation:** Proven in `SchemaAndConstraintsIntegrationTest.partialUniqueIndex_enforcesSingleActiveJobPerUrl()`, which confirms PostgreSQL throws a duplicate key violation on the second active job, but allows new jobs once the prior job's status is updated to `DONE`.
