# MarketScout AI

> **Add a competitor's pricing page. Get a trustworthy alert when prices or plans change, with before-and-after proof, and no false alarms caused by LLM noise.**

MarketScout AI is an automated, secure competitive intelligence platform. It tracks competitor pricing pages, filters volatile boilerplate and prompt-injection vectors, performs consensus grounded extraction, computes mathematical before-and-after diffs with exact `BigDecimal` precision, confirms significant changes via automated re-crawling, and dispatches sanitized alert notifications to Slack and Discord.

---

## 1. Core Architecture & Pipeline

MarketScout AI enforces a deterministic pipeline where untrusted web content and LLM outputs are strictly validated, grounded, and bounded before database persistence. No generative LLM-written text is ever stored for display, presented in the UI, or transmitted in webhook notifications.

```mermaid
flowchart TD
    A["Scheduler or Manual Scan"] --> B["PostgreSQL Queue (crawl_jobs)"]
    B --> C["Worker Claim (FOR UPDATE SKIP LOCKED)"]
    C --> D["UrlPolicy + robots.txt + Domain Rate Limiter"]
    D --> E["SafeHttpClient (Connection-Time DNS Resolver & SSRF Guard)"]
    E --> F["HtmlSanitizer (Strip Hidden Elements, Comments, Injections)"]
    F --> G["Flexmark Markdown & NFKC Normalizer"]
    G --> H{"SHA-256 Hash == Last Baseline?"}
    H -- "Yes (Unchanged)" --> I["Record UNCHANGED (Zero LLM Calls)"]
    H -- "No (Content Modified)" --> J["LlmClient Consensus Extraction (2x Runs, Temp 0, Nonce Delimited)"]
    J --> K["Grounding Checker (Source Token Verification) + Bounds Validation"]
    K --> L["PricingDiffService (Pure Java BigDecimal Arithmetic)"]
    L --> M["Severity & Anomaly Detection"]
    M --> N{"Is High Change or Anomaly?"}
    N -- "Anomaly Detected" --> O["NEEDS_REVIEW (Admin Approval Required)"]
    N -- "High Change" --> P["PENDING_CONFIRMATION (Scheduled Confirmation Recrawl)"]
    N -- "Medium / Low Change" --> Q["CONFIRMED (Move Baseline & Write price_points)"]
    P --> Q
    O -- "Admin Accepts" --> Q
    Q --> R["Alert Outbox (Transactional alert_deliveries)"]
    R --> S["SafeHttpClient Dispatcher (Encrypted AES-GCM Webhooks to Slack & Discord)"]
```

---

## 2. Security Controls & Proof Matrix

Every security mitigation is enforced test-first. Below is the mapping of threat mitigations to the automated test suites proving each control:

| ID | Security Threat & Control | Automated Test Suite / Verification |
|---|---|---|
| **S1 / A1–A5** | **SSRF & DNS Rebinding**: Resolves IP at connect-time inside custom resolver; rejects private CIDRs, cloud metadata (`169.254.169.254`), non-web ports, and redirects. | [`SafeHttpClientTest.java`](backend/src/test/java/com/marketscout/fetch/SafeHttpClientTest.java), [`ValidatingDnsResolverTest.java`](backend/src/test/java/com/marketscout/fetch/ValidatingDnsResolverTest.java), [`UrlPolicyTest.java`](backend/src/test/java/com/marketscout/fetch/UrlPolicyTest.java), [`IpBlocklistTest.java`](backend/src/test/java/com/marketscout/fetch/IpBlocklistTest.java) |
| **S1** | **Outbound Client Restriction**: ArchUnit enforces that no external HTTP clients can be instantiated outside `com.marketscout.fetch`. | [`ArchitectureTest.java`](backend/src/test/java/com/marketscout/ArchitectureTest.java) |
| **S5 / B1–B3** | **Prompt Injection & Hidden Content Defense**: Jsoup sanitizer strips CSS `display:none`, `opacity:0`, `aria-hidden`, comments, and injection directives (`ignore previous instructions`). | [`HtmlSanitizerTest.java`](backend/src/test/java/com/marketscout/content/HtmlSanitizerTest.java), [`ContentPipelineTest.java`](backend/src/test/java/com/marketscout/content/ContentPipelineTest.java) |
| **S6 / B4–B6** | **Extraction Grounding & Consensus**: 2 independent extractions must match; all extracted numbers, currencies, and features must ground in normalized source text. | [`GroundingCheckerTest.java`](backend/src/test/java/com/marketscout/extract/GroundingCheckerTest.java), [`PricingExtractorTest.java`](backend/src/test/java/com/marketscout/extract/PricingExtractorTest.java) |
| **A6 / B6** | **Zero-Double Math**: All price deltas and percentages use Java `BigDecimal` (`HALF_UP`). Property tests assert floating-point inaccuracies never occur. | [`PricingDiffServiceTest.java`](backend/src/test/java/com/marketscout/diff/PricingDiffServiceTest.java) |
| **S3 / D1** | **Tenant Isolation**: Principal-derived `workspaceId` only. Cross-workspace ID access strictly returns `404 Not Found`, never `403`. | [`TenantIsolationTestSupport.java`](backend/src/test/java/com/marketscout/tenancy/TenantIsolationTestSupport.java), [`CompetitorControllerTest.java`](backend/src/test/java/com/marketscout/competitor/CompetitorControllerTest.java) |
| **S7 / C1–C5** | **Session & Cookie Security**: SHA-256 hashed 256-bit session tokens, `__Host-ms_session` cookie (`httpOnly`, `Secure`, `SameSite=Lax`), sliding expiry, and Origin/CSRF verification. | [`SessionServiceTest.java`](backend/src/test/java/com/marketscout/security/SessionServiceTest.java), [`SecurityFilterChainTest.java`](backend/src/test/java/com/marketscout/security/SecurityFilterChainTest.java) |
| **D6 / E2** | **Encrypted Webhook Outbox & Mention Sanitization**: Webhook URLs encrypted at rest with AES-256-GCM. Templates strip `@everyone`, `<@...>`, and link manipulation. | [`CryptoServiceTest.java`](backend/src/test/java/com/marketscout/alert/CryptoServiceTest.java), [`MessageSanitizerTest.java`](backend/src/test/java/com/marketscout/alert/MessageSanitizerTest.java) |
| **A10 / F3–F5**| **Hardened Infrastructure**: Non-root containers, read-only root filesystems, `cap_drop: [ALL]`, fixed Docker subnet, and `iptables` metadata blocking. | [`compose.prod.yml`](deploy/compose.prod.yml), [`firewall.sh`](deploy/firewall.sh), [`hardening.md`](deploy/hardening.md) |

---

## 3. Quickstart: Run Locally in 3 Commands

MarketScout AI runs locally without third-party external dependencies:

```bash
# 1. Start development PostgreSQL and Mock Competitor
docker compose up -d

# 2. Start the Spring Boot Backend (Terminal 1)
mvn spring-boot:run --file backend/pom.xml

# 3. Start the Next.js Frontend (Terminal 2)
cd frontend && npm run dev
```

Open [http://localhost:3000](http://localhost:3000) in your browser. Click **Try the demo** to enter the read-only sandbox.

---

## 4. 90-Second Demo Walkthrough

1. **Access Demo**: Click **Try the demo** on the login page to enter a read-only seeded workspace with historical pricing trends.
2. **Review Pricing Matrix**: Inspect the side-by-side pricing matrix across tracked competitors, rendered in native currencies.
3. **Simulate Price Drop**: Click **Simulate price drop** on the interactive dashboard panel.
4. **Observe Real-Time Pipeline**:
   - The mock competitor drops its *Pro* tier from `$49.00` to `$39.00`.
   - The crawl worker claims the scan, passes `UrlPolicy`, strips volatile timestamps, and extracts structured data.
   - The diff engine calculates an exact **`-20.41%`** price drop in `BigDecimal`.
   - The event appears in the Changes feed with green/red diff comparisons and anomaly validation.
5. **Reset Scenario**: Click **Reset** to return the mock competitor and demo workspace to clean baselines.

### Demo Video
[![MarketScout AI Demo Video](https://img.shields.io/badge/Demo_Video-Watch_90s_Walkthrough-blue?style=for-the-badge&logo=youtube)](#) *(Recorded demo walkthrough video placeholder)*

---

## 5. Technology Stack

- **Backend**: Java 21, Spring Boot (Spring MVC, Spring Data JPA, Spring Security), Virtual Threads enabled for crawler I/O, Apache HttpClient 5, Jsoup, Flexmark, Bucket4j, Flyway, PostgreSQL 16.
- **Frontend**: Next.js 15 (App Router, Standalone mode), TypeScript, Tailwind CSS, TanStack Query, Recharts, Lucide Icons.
- **Reverse Proxy & Deployment**: Caddy (automatic HTTPS, request size limiting), Docker Compose, Ubuntu LTS, iptables egress firewall.
- **LLM Integrations**: Google Gemini API (`gemini-1.5-flash`), Ollama (local models), and `FakeLlmClient` for 100% offline unit/integration testing.

---

## 6. Known Limitations

- **Static HTML Only (MVP)**: MarketScout AI currently crawls server-rendered HTML and comparison tables. Complex client-side Single Page Applications requiring JavaScript execution are scheduled for Phase 13 via isolated browser rendering.
- **Single Instance**: Designed for single-VM high-efficiency deployment using in-memory Bucket4j rate limiters and PostgreSQL `FOR UPDATE SKIP LOCKED`.
- **No Foreign Exchange (FX) Conversion**: Prices are tracked and compared in their native currencies (e.g. USD, EUR, INR) without synthetic FX adjustments.

---

## 7. Legal & Ethical Scraping Notice

- MarketScout AI crawls **publicly accessible pricing pages only**. It does not bypass paywalls, authentication gates, CAPTCHAs, or anti-bot verification mechanisms.
- All outbound crawlers strictly obey `robots.txt` disallow rules and identify themselves with an explicit `User-Agent: MarketScoutBot/1.0 (+https://yourdomain.com/contact)` header.
- Automated crawl rates are throttled to a default rate limit of 1 request per 5 seconds per domain.
- Users are solely responsible for ensuring their monitoring workflows comply with applicable local laws and target websites' terms of service.
