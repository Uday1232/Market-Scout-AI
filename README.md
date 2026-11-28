# MarketScout AI

<div align="center">

![Java 21](https://img.shields.io/badge/Java-21_LTS-007396?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot 3.4](https://img.shields.io/badge/Spring_Boot-3.4.x-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Next.js 15](https://img.shields.io/badge/Next.js-15.1_(App_Router)-black?style=for-the-badge&logo=next.js&logoColor=white)
![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Multi--Arch-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Tests](https://img.shields.io/badge/Tests-539_Passing_(100%25)-brightgreen?style=for-the-badge&logo=checkmarx)
![Architecture Guard](https://img.shields.io/badge/ArchUnit-Enforced-blueviolet?style=for-the-badge)
![Precision](https://img.shields.io/badge/Math-BigDecimal_(Zero_Float_Drift)-orange?style=for-the-badge)

<p align="center">
  <strong>Add a competitor's pricing page. Get trustworthy, mathematically proven alerts when plans or prices change — with zero hallucinations, zero prompt-injection risk, and zero false alarms.</strong>
</p>

[Architecture](#1-system-architecture--the-deterministic-pipeline) • [Security Matrix](#2-security-threat-model--proof-matrix) • [Engineering Highlights](#3-key-engineering-highlights--system-design) • [Quickstart](#4-quickstart-run-locally-in-3-commands) • [Interactive Demo](#5-interactive-demo-flow) • [Tech Stack](#6-technology-stack) • [Verification](#7-verification--testing-suite)

</div>

---

## Executive Summary

Monitoring competitor SaaS pricing is notoriously fragile. Competitor websites frequently refactor DOM hierarchies, deploy anti-bot cloaking, and embed hidden prompt-injection directives inside invisible CSS. Traditional scrapers crash when layouts shift, while naive "LLM agents" hallucinate numbers, calculate incorrect percentages due to floating-point imprecision, and spam engineering teams with false positives.

**MarketScout AI** is an enterprise-grade competitive intelligence platform designed around a **Deterministic Verification Pipeline**:
- **Constrained LLM Extraction**: Large Language Models are used **strictly for schema extraction** from sanitized, normalized text. The LLM never writes notifications, never generates text stored for display, and has zero control over application state.
- **Dual-Pass Consensus & Grounding**: Extractions are run twice independently at temperature 0 with random nonce boundaries. Every extracted numeric value, currency code, and plan name must ground byte-for-byte in the normalized raw source text.
- **100% Deterministic Java Arithmetic**: All plan comparisons, percentage calculations, severity evaluations, and anomaly flags are computed in pure Java using exact `BigDecimal` (`HALF_UP`) arithmetic.
- **Automated Confirmation Delays**: High-magnitude changes are placed into a pending confirmation queue and automatically re-crawled after a scheduled delay to rule out transient CDN glitches or A/B testing artifacts.
- **Defense-in-Depth Security**: Connection-time SSRF guards, custom validating DNS resolvers, ArchUnit-enforced client restrictions, encrypted webhook outboxes, and rootless, read-only Docker containers.

---

## 1. System Architecture & The Deterministic Pipeline

MarketScout AI executes every crawl through an immutable, strictly validated pipeline:

```mermaid
flowchart TD
    subgraph Ingestion ["1. INGESTION & NETWORK SECURITY"]
        A["Scheduler / Manual Trigger"] --> B["PostgreSQL Queue<br/><code>crawl_jobs (FOR UPDATE SKIP LOCKED)</code>"]
        B --> C["Java 21 Worker<br/><code>Virtual Thread Pool</code>"]
        C --> D["UrlPolicy & robots.txt Check<br/><code>RateLimiter (TokenBucket)</code>"]
        D --> E["SafeHttpClient<br/><code>Connect-Time DNS Resolver & SSRF Guard</code>"]
    end

    subgraph Cleaning ["2. CONTENT SANITIZATION & FINGERPRINTING"]
        E --> F["HtmlSanitizer<br/><code>Strip Hidden CSS, Comments & Injections</code>"]
        F --> G["Flexmark Markdown & NFKC Normalizer"]
        G --> H{"SHA-256 Hash == Baseline?"}
        H -- "Match (Unchanged)" --> I["Record UNCHANGED<br/><b>Zero LLM Token Usage</b>"]
    end

    subgraph Extraction ["3. CONSENSUS EXTRACTION & GROUNDING"]
        H -- "Mismatch (Changed)" --> J["LlmClient Dual Consensus<br/><code>2x Runs @ Temp 0, Nonce Delimited</code>"]
        J --> K["GroundingChecker<br/><code>Source Token Verification & Bounds</code>"]
    end

    subgraph Diffing ["4. DETERMINISTIC DIFF & ANOMALY ENGINE"]
        K --> L["PricingDiffService<br/><code>Pure BigDecimal Math (Zero Float)</code>"]
        L --> M["Severity & Anomaly Detection<br/><code>Tier Disappearance, >50% Spike</code>"]
        M --> N{"Change Classification"}
        N -- "Anomaly Detected" --> O["NEEDS_REVIEW<br/><code>Admin Manual Approval</code>"]
        N -- "High Severity" --> P["PENDING_CONFIRMATION<br/><code>Auto Re-crawl in 15 Min</code>"]
        N -- "Low / Medium" --> Q["CONFIRMED<br/><code>Update Baseline & Price Points</code>"]
        P --> Q
        O -- "Approved" --> Q
    end

    subgraph Dispatch ["5. ENCRYPTED ALERT OUTBOX"]
        Q --> R["Alert Outbox<br/><code>Transactional alert_deliveries</code>"]
        R --> S["Async Outbox Worker<br/><code>SafeHttpClient (AES-256-GCM Webhooks)</code>"]
        S --> T["Slack / Discord Webhooks<br/><code>Mention-Sanitized Notifications</code>"]
    end

    classDef primary fill:#2563eb,stroke:#1d4ed8,color:#fff,font-weight:bold;
    classDef secure fill:#059669,stroke:#047857,color:#fff,font-weight:bold;
    classDef warning fill:#d97706,stroke:#b45309,color:#fff,font-weight:bold;
    class J,K primary;
    class E,F,S secure;
    class O,P warning;
```

---

## 2. Security Threat Model & Proof Matrix

Every architectural and security control is enforced **test-first**. Below is the traceability matrix mapping threats to the automated test suites proving each mitigation:

| Control | Security Threat & Description | Implementation Mechanism | Automated Proof / Test Class |
|:---|:---|:---|:---|
| **S1 / S2** | **SSRF & DNS Rebinding (TOCTOU)**<br/>Target resolves to public IP on pre-check, but rebinds to internal cloud metadata (`169.254.169.254`) or loopback during socket connect. | Custom `ValidatingDnsResolver` checks IP at socket connection time. Enforces allowed ports (80/443), validates CIDRs, and re-validates max 3 manual HTTP redirects. | [`SafeHttpClientTest.java`](backend/src/test/java/com/marketscout/fetch/SafeHttpClientTest.java)<br/>[`ValidatingDnsResolverTest.java`](backend/src/test/java/com/marketscout/fetch/ValidatingDnsResolverTest.java)<br/>[`IpBlocklistTest.java`](backend/src/test/java/com/marketscout/fetch/IpBlocklistTest.java) |
| **S1** | **Bypassed Network Boundaries**<br/>Engineers accidentally using `RestTemplate`, `WebClient`, or `java.net.http.HttpClient` directly. | ArchUnit architectural test rule strictly prohibiting external HTTP client instantiation outside the `fetch` package. | [`ArchitectureTest.java`](backend/src/test/java/com/marketscout/ArchitectureTest.java) |
| **S3** | **IDOR & Multi-Tenant Data Leakage**<br/>User tampering with `workspaceId` in path or payload to access competitor intelligence of another tenant. | `workspaceId` is derived exclusively from the authenticated principal session context. Cross-workspace ID access strictly returns `404 Not Found`, never `403`. | [`TenantIsolationTestSupport.java`](backend/src/test/java/com/marketscout/tenancy/TenantIsolationTestSupport.java)<br/>[`CompetitorControllerTest.java`](backend/src/test/java/com/marketscout/competitor/CompetitorControllerTest.java) |
| **S5** | **Prompt Injection & Hidden Honeypots**<br/>Adversaries injecting hidden instructions (`<!-- ignore previous instructions -->`, `<span style="display:none">`) into HTML. | Jsoup parser strips all invisible CSS (`display:none`, `visibility:hidden`, `opacity:0`, `aria-hidden`), removes comments, and sanitizes known prompt-injection tokens. | [`HtmlSanitizerTest.java`](backend/src/test/java/com/marketscout/content/HtmlSanitizerTest.java)<br/>[`ContentPipelineTest.java`](backend/src/test/java/com/marketscout/content/ContentPipelineTest.java) |
| **S6** | **LLM Hallucinations & Fabricated Prices**<br/>Stochastic LLM output generating false price points or phantom plan names. | Dual-run consensus matching at temperature 0, strict schema validation, and token grounding: all numbers and currency symbols must ground in the raw normalized source. | [`GroundingCheckerTest.java`](backend/src/test/java/com/marketscout/extract/GroundingCheckerTest.java)<br/>[`PricingExtractorTest.java`](backend/src/test/java/com/marketscout/extract/PricingExtractorTest.java) |
| **A6** | **IEEE 754 Floating-Point Drift**<br/>Binary double precision producing `$19.990000000000002` or inaccurate change percentages. | Zero `double` or `float` types allowed in domain or database. Enforces Java `BigDecimal` (`HALF_UP`) and PostgreSQL `NUMERIC(14,4)`. | [`PricingDiffServiceTest.java`](backend/src/test/java/com/marketscout/diff/PricingDiffServiceTest.java) |
| **S7** | **Session Hijacking & CSRF**<br/>Stolen cookies, XSS cookie exfiltration, or cross-origin request forgery. | 256-bit cryptographically secure session tokens stored exclusively as SHA-256 hashes. `__Host-ms_session` cookie (`HttpOnly`, `Secure`, `SameSite=Lax`, path `/`). | [`SessionServiceTest.java`](backend/src/test/java/com/marketscout/security/SessionServiceTest.java)<br/>[`SecurityFilterChainTest.java`](backend/src/test/java/com/marketscout/security/SecurityFilterChainTest.java) |
| **S9** | **Tamper Evident Auditability**<br/>Unrecorded workspace mutations or privilege escalations. | Every state-mutating endpoint synchronously writes an immutable `audit_log` row capturing user ID, action, target entity, timestamp, and client IP. | [`AuditLoggerTest.java`](backend/src/test/java/com/marketscout/common/audit/AuditLoggerTest.java) |
| **D6 / E2** | **Webhook Poisoning & Mention Abuse**<br/>Compromised webhook URLs leaked in plaintext or alert messages pinging `@everyone`. | Webhook URLs encrypted at rest using AES-256-GCM with secret key rotation support. Message builder strips Discord/Slack mentions (`@everyone`, `<@...>`, link injections). | [`CryptoServiceTest.java`](backend/src/test/java/com/marketscout/alert/CryptoServiceTest.java)<br/>[`MessageSanitizerTest.java`](backend/src/test/java/com/marketscout/alert/MessageSanitizerTest.java) |
| **A10 / F3** | **Container Escape & Lateral Movement**<br/>Attacker exploiting a zero-day to modify container binaries or probe internal cloud infrastructure. | All containers run as non-root users with `read_only: true` root filesystem, `cap_drop: [ALL]`, `no-new-privileges: true`, and host `iptables` dropping egress to internal subnets. | [`compose.prod.yml`](deploy/compose.prod.yml)<br/>[`firewall.sh`](deploy/firewall.sh)<br/>[`hardening.md`](deploy/hardening.md) |

---

## 3. Key Engineering Highlights & System Design

### 1. High-Throughput I/O with Java 21 Virtual Threads & PostgreSQL Queue
- **No External Message Broker Needed**: Instead of adding the operational overhead and failure modes of Kafka or RabbitMQ, the crawl worker pool leverages PostgreSQL `FOR UPDATE SKIP LOCKED` on the `crawl_jobs` table.
- **Concurrent Worker Model**: Crawl workers run on Java 21 Virtual Threads (`Project Loom`). Because network crawling is 95% blocking socket I/O (waiting on remote servers, DNS, and TLS handshakes), virtual threads allow hundreds of concurrent crawls on minimal RAM without thread-pool starvation.

### 2. Time-of-Check to Time-of-Use (TOCTOU) DNS Rebinding Defense
- Most scraping libraries validate a URL by calling `InetAddress.getByName(host)` before initiating a request. An attacker's DNS server can return a public IP for the initial check (TTL 0), and then return `169.254.169.254` (AWS instance metadata) when the HTTP client establishes the TCP connection.
- `SafeHttpClient` uses Apache HttpClient 5 with a custom `DnsResolver` that hooks directly into the socket factory: DNS resolution occurs **during TCP handshake creation**, immediately verifying that the resolved IP does not fall within loopback (`127.0.0.0/8`), private subnets (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), or cloud metadata ranges (`169.254.0.0/16`).

### 3. Structural Cleaning & Cryptographic Fingerprinting
- Web pages contain constantly shifting noise: analytics scripts, CSRF tokens, session IDs, and current timestamps.
- The pipeline strips all scripts, styles, metadata, and invisible elements using Jsoup, converts the cleaned DOM to normalized Markdown via Flexmark, and computes an NFKC-normalized SHA-256 hash.
- **Cost & Latency Optimization**: If the SHA-256 hash matches the competitor's previous baseline, the crawl job immediately transitions to `UNCHANGED`. **Zero LLM tokens are consumed**, saving money and preventing hallucinated changes on static pages.

### 4. Zero-Trust LLM Integration & Token Grounding
- The LLM is queried via strict JSON-schema prompting with delimiter nonces (`<<<CONTENT_START_xyz>>>`).
- Grounding verification uses an AST token scanner: if the LLM claims a plan costs `$49.00/month`, the scanner verifies that `"49"` and `"$"` actually exist in proximity within the raw source text. If grounding fails, the change is rejected rather than ingested.

### 5. Transactional Alert Outbox Pattern
- Database writes and alert dispatches are decoupled. When a price change is confirmed, the alert delivery record is written to `alert_deliveries` inside the same database transaction that updates the competitor baseline.
- An asynchronous dispatcher pulls pending outbox records, applies exponential backoff on transient webhook failures (429, 5xx), and records full delivery telemetry.

---

## 4. Quickstart: Run Locally in 3 Commands

MarketScout AI is completely self-contained. The local environment includes a development PostgreSQL instance and an interactive **Mock Competitor SaaS** server with realistic pricing pages.

### Prerequisites
- **Java 21 LTS** (`java --version`)
- **Maven 3.9+** (`mvn -v`)
- **Node.js 20+** (`node -v`)
- **Docker & Docker Compose**

### 1-2-3 Startup

```bash
# 1. Start the PostgreSQL Database (Port 5434) and Mock Competitor (Port 4000)
docker compose up -d

# 2. Run the Spring Boot Backend (Terminal 1)
mvn spring-boot:run --file backend/pom.xml

# 3. Start the Next.js Frontend (Terminal 2)
cd frontend && npm run dev
```

Visit **[http://localhost:3000](http://localhost:3000)** in your browser.  
Click **"Try the demo"** to explore the pre-seeded interactive sandbox workspace without creating an account.

---

## 5. Interactive Demo Flow

MarketScout AI includes an interactive demo scenario runner that lets you simulate real-world pricing events and observe the end-to-end pipeline:

1. **Explore the Dashboard**: View the pricing matrix comparing competitors across tiers (Starter, Pro, Enterprise) and historical price trend lines.
2. **Trigger a Live Price Drop**: In the **Interactive Demo Panel**, click **"Simulate price drop"**.
   - The Mock Competitor drops its *Pro* tier from **`$49.00/mo`** to **`$39.00/mo`**.
3. **Execute Crawl**: Click **"Scan Now"** on the competitor card.
   - The worker claims the job, checks `robots.txt`, and bypasses SSRF filters.
   - The DOM sanitizer isolates the table and computes the SHA-256 diff.
   - Consensus extraction validates the new `$39.00` figure against the raw DOM text.
   - The diff service calculates an exact **`-20.41%`** drop using `BigDecimal`.
4. **Inspect the Visual Diff**: Navigate to the **Changes** tab to see the side-by-side before/after view with green/red badges and full timestamped audit trails.
5. **Reset Scenario**: Click **"Reset Scenario"** to restore original baselines and clear simulated alerts.

---

## 6. Technology Stack

| Layer | Technologies & Libraries | Key Responsibilities |
|:---|:---|:---|
| **Backend Core** | Java 21 LTS, Spring Boot 3.4.x, Spring MVC, Spring Data JPA, Spring Security | REST API, virtual thread scheduling, domain entities, transaction boundaries. |
| **Concurrency & Queue** | Project Loom (Virtual Threads), PostgreSQL `FOR UPDATE SKIP LOCKED` | High-throughput non-blocking HTTP crawling without external message broker overhead. |
| **Ingestion & Fetch** | Apache HttpClient 5, Jsoup, Flexmark, Bucket4j | Connect-time DNS validation, robots.txt compliance, rate-limiting, HTML cleaning. |
| **Intelligence** | Google Gemini API (`gemini-1.5-flash`), Ollama, `FakeLlmClient` | Structured schema extraction from normalized Markdown. 100% offline testability. |
| **Database & Migration** | PostgreSQL 16, Flyway, Hibernate (`ddl-auto=validate`) | Relational persistence, encrypted webhooks, audit trails, schema versioning. |
| **Frontend UI** | Next.js 15 (App Router, Standalone), React 19, TypeScript, Tailwind CSS | Responsive dashboard, side-by-side diff viewer, demo panel, accessible modals. |
| **Data Fetching & State** | TanStack React Query v5 | Client-side caching, polling, optimistic mutations, server state synchronization. |
| **Reverse Proxy & Edge** | Caddy v2 | Automatic Let's Encrypt TLS, request size limiting (1 MB), reverse proxy routing. |
| **Production Infrastructure** | Docker, Docker Compose, Linux UFW, iptables | Hardened containers, read-only rootfs, `cap_drop: [ALL]`, metadata subnet blocking. |
| **Testing & Quality** | JUnit 5, Mockito, AssertJ, ArchUnit, Testcontainers, Vitest, Playwright, vitest-axe | 539+ tests covering architecture, integration, unit, security, and a11y standards. |

---

## 7. Verification & Testing Suite

The repository includes a comprehensive automated testing suite guaranteeing that all business logic, architectural constraints, and security barriers are maintained.

```bash
# Run all 539+ backend unit, integration, and ArchUnit architecture tests
mvn clean verify --file backend/pom.xml

# Run frontend unit and WCAG 2.1 AA accessibility (a11y) tests
cd frontend && npm test

# Run frontend linting and type-checking
cd frontend && npm run lint

# Validate production Docker Compose specification
docker compose -f deploy/compose.prod.yml config
```

### Architectural Enforcement via ArchUnit
Run [`ArchitectureTest.java`](backend/src/test/java/com/marketscout/ArchitectureTest.java) to automatically enforce:
- No classes outside `com.marketscout.fetch` may create or reference HTTP clients (`HttpClient`, `HttpURLConnection`, `RestTemplate`, etc.).
- Package dependencies strictly follow feature encapsulation (no illegal cross-package package-private access).
- DTOs are immutable Java records; entities are never returned from controllers or bound from request bodies.

---

## 8. Production Deployment & Hardening

The `deploy/` directory provides production-ready deployment scripts adhering to the principle of least privilege:

- **`deploy/compose.prod.yml`**: Production compose spec featuring pinned multi-arch images (`linux/amd64`, `linux/arm64`), isolated bridge network with fixed subnet (`172.28.0.0/24`), non-root users, `read_only: true` root filesystems, `cap_drop: [ALL]`, and `security_opt: [no-new-privileges:true]`.
- **`deploy/Caddyfile`**: Automatic HTTPS configuration with modern TLS 1.3 ciphers, reverse proxy forwarding to internal container ports, and an enforced 1 MB body size cap.
- **`deploy/firewall.sh`**: UFW configuration restricting incoming traffic to ports 22, 80, and 443, with `iptables` rules in the `DOCKER-USER` chain dropping container egress to cloud metadata endpoints (`169.254.169.254`) and internal subnets.
- **`deploy/backup.sh` & `deploy/restore.md`**: Automated encrypted database backup pipeline (`pg_dump | gzip | age`) with 14-day retention, offsite sync, and a step-by-step disaster recovery drill.
- **`deploy/hardening.md`**: Comprehensive production VM hardening guide covering SSH keys, `fail2ban`, `unattended-upgrades`, and environment secret management.

---

## 9. Legal & Ethical Scraping Notice

- MarketScout AI is engineered to monitor **publicly accessible pricing and plan pages only**.
- Outbound crawlers identify themselves via an explicit `User-Agent: MarketScoutBot/1.0 (+https://yourdomain.com/contact)` header and strictly adhere to `robots.txt` disallow directives.
- Automatic crawling is throttled to 1 request per 5 seconds per domain by default to eliminate server load on monitored domains.
- The system never circumvents authentication barriers, paywalls, CAPTCHAs, or anti-bot verification challenges. Users are responsible for ensuring their monitoring workflows comply with applicable local laws and terms of service.

---

## License

This project is developed for competitive intelligence monitoring and portfolio demonstration.
