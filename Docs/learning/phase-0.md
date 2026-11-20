# Phase 0: Repo, Rules, and Tooling — Learning Walkthrough

## 1. Overview & Mechanics
Phase 0 establishes the monorepo foundation, structural boundaries, and security enforcement tooling for MarketScout AI before implementing domain features.

Key components established:
- **Build Infrastructure:** Configured Maven targeting Java 21 bytecode with Spring Boot 4.2.0, JaCoCo 0.8.16, and version enforcement via `maven-enforcer-plugin`.
- **Structural Integrity:** Established package layout across features, isolating HTTP outbound capabilities to strictly vetted modules.
- **Fail-Fast Startup Guard:** Invariant validator running during singleton initialization (`@PostConstruct`) that prevents application startup under production when security constraints are violated.
- **Cross-Cutting Safety:** RFC 7807 ProblemDetail response handling, MDC-driven request tracing with `X-Request-ID`, and automated log redaction for authentication tokens, cookies, passwords, and webhook URLs.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `ArchitectureTest.java`
* **Purpose:** Automates enforcement of architectural Rule S1 via ArchUnit.
* **Mechanism:**
  - Evaluates all production classes in `com.marketscout..`.
  - Prohibits dependencies on `org.apache.hc..`, `java.net.http..`, `RestTemplate`, `RestClient`, `WebClient`, and `HttpURLConnection` outside `com.marketscout.fetch` and `com.marketscout.extract.llm`.
  - Disallows calls to `java.net.URL.openConnection()` across unauthorized packages.
* **Why it matters:** Ensures accidental direct HTTP client creation or library misuse cannot bypass SSRF protections, connection-time DNS validation, or rate limits.

### 2. `StartupGuard.java`
* **Purpose:** Enforces production security preconditions before the server opens its listening port.
* **Mechanism:**
  - Evaluates active profiles during the `@PostConstruct` lifecycle hook.
  - When running under the `prod` profile:
    1. Rejects non-empty `SSRF_ALLOWED_PRIVATE_HOSTS` (preventing developer loopback mocks from leaking to production).
    2. Enforces `SESSION_COOKIE_SECURE=true` (guaranteeing cookies are sent only via HTTPS).
    3. Requires a non-blank `ENCRYPTION_KEY` (preventing unencrypted storage of webhook configurations).
* **Why it matters:** Throws an `IllegalStateException` during context refresh, aborting boot before embedded Tomcat binds to the network.

### 3. `GlobalExceptionHandler.java`
* **Purpose:** Sanitizes all API errors into RFC 7807 `ProblemDetail` structures.
* **Mechanism:**
  - Extends `ResponseEntityExceptionHandler` and captures uncaught `Exception` instances.
  - Returns standard HTTP status codes accompanied by stable machine-readable codes (`ErrorCode.INTERNAL_ERROR`, `ErrorCode.VALIDATION_FAILED`).
  - Emits generic error descriptions and omits internal stack traces, SQL syntax fragments, and backend topology details.
* **Why it matters:** Satisfies Rule S8 to eliminate information disclosure vectors for external observers.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q1: What does the ArchUnit rule prevent?
**Answer:** The ArchUnit rule prevents any developer or future feature from creating or invoking raw HTTP clients (such as `RestTemplate`, `RestClient`, `WebClient`, Apache HttpClient, or `java.net.URL.openConnection`) in any package outside `com.marketscout.fetch` and `com.marketscout.extract.llm`. This guarantees that outbound network traffic cannot circumvent our connection-time DNS rebind validation, hop-limited redirect policy, or payload size limits.

### Q2: What does the production startup guard stop?
**Answer:** The startup guard stops the application from launching in production if misconfigured with dev-only overrides. Specifically, it prevents starting if `SSRF_ALLOWED_PRIVATE_HOSTS` contains private endpoints, if session cookies are marked non-secure (`SESSION_COOKIE_SECURE=false`), or if the database encryption key (`ENCRYPTION_KEY`) is omitted.

### Break-It-on-Purpose Check
- **Experiment:** If a class outside `com.marketscout.fetch` or `com.marketscout.extract.llm` imports or instantiates `RestTemplate`, `RestClient`, or calls `URL.openConnection()`, running `mvn test` immediately fails the `ArchitectureTest.outbound_http_clients_restricted` or `no_url_open_connection` rule.
