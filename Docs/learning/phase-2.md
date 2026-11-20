# Phase 2: SafeHttpClient & SSRF Defense — Learning Walkthrough

## 1. Overview & Mechanics
Phase 2 builds the core outbound HTTP security infrastructure for MarketScout AI. Outbound web crawling and webhook dispatching are critical attack surfaces that expose systems to Server-Side Request Forgery (SSRF), DNS rebinding, internal network reconnaissance, response bombs, and crawler abuse.

Key components implemented in `com.marketscout.fetch`:
- **`UrlPolicy`:** Syntactic URL normalization, scheme and port enforcement (HTTP/HTTPS only; HTTPS enforced under `prod`; ports restricted to 80/443), fragment stripping, userinfo/credential rejection, backslash blocking, 2048-character bounding, and IDN Punycode host conversion.
- **`IpBlocklist`:** Comprehensive CIDR evaluation for 20+ private, link-local, multicast, documentation, and reserved ranges across IPv4 and IPv6. Includes explicit unwrapping of IPv4-mapped IPv6 addresses (`::ffff:0:0/96`).
- **`ValidatingDnsResolver`:** Custom Apache HttpClient 5 `DnsResolver` that validates all A and AAAA records at connect time. Rejects the request if *any* resolved address is in a blocked range and passes validated addresses directly to the connection manager, preventing DNS rebinding TOCTOU gaps.
- **`SafeHttpClient`:** Hardened HTTP client with disabled client-level redirects, disabled cookies, disabled proxy, and disabled automatic decompression. Enforces manual 3-hop redirect inspection, prevents HTTPS-to-HTTP downgrade, sends an explicit `User-Agent` with contact URL, enforces a strict `Content-Type` allowlist (`text/html`, `application/xhtml+xml`), decodes stream bodies through a bounded wrapper capping decoded payload at 2 MB to neutralize gzip/deflate bombs, and bounds total execution time to 15 seconds.
- **`WafDetector`:** Inspects response codes (403, 429, 503), Cloudflare headers (`cf-ray`, `cf-mitigated`, `server: cloudflare`), and challenge page markers ("Just a moment...", "Attention Required!"), extracting `Retry-After` seconds.
- **`RobotsService`:** RFC-compliant robots exclusion checking using `crawler-commons` for `MarketScoutBot`. Features a 24-hour cache for successful rules and a 1-hour cache for 5xx/timeout failures.
- **`DomainRateLimiter`:** Enforces 1 request per 5 seconds per domain using virtual-thread coordination and an injected `Clock`.
- **`WebhookUrlPolicy`:** Enforces exact host allowlists (`hooks.slack.com` with `/services/`, `discord.com` and `discordapp.com` with `/api/webhooks/`), rejecting look-alike hosts and non-HTTPS schemes.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `ValidatingDnsResolver.java`
* **Purpose:** Validates resolved IP addresses at socket connection time and prevents DNS rebinding exploits.
* **Mechanism:**
  - Plugs directly into Apache HttpClient 5's `PoolingHttpClientConnectionManager`.
  - When the client connects, `resolve(String host)` resolves all A and AAAA records via delegate DNS.
  - Checks every resolved address against `IpBlocklist`. If **any** address is blocked, the resolution immediately throws `UrlBlockedException`.
  - Returns the validated `InetAddress[]` directly to the socket connector so the operating system connects to the validated IP without triggering a second DNS lookup.
  - Provides a strictly scoped bypass mechanism for `SSRF_ALLOWED_PRIVATE_HOSTS` only in non-production profiles.
* **Why it matters:** Defeats DNS rebinding and multi-A split-brain attacks where an attacker provides both public and private IP addresses in round-robin DNS.

### 2. `SafeHttpClient.java`
* **Purpose:** Orchestrates secure HTTP fetching with strict resource bounds and redirect supervision.
* **Mechanism:**
  - Disables client-level redirect following (`setRedirectsEnabled(false)`). Instead, manages a manual redirect loop with a hard cap of 3 hops.
  - Enforces invariant check: if a previous hop scheme was `https` and the next target is `http`, throws `UrlBlockedException` to prevent credential or payload leaks over unencrypted transport.
  - Disables automatic HTTP decompression (`disableContentCompression()`). Streams the raw response through `wrapDecompressionStream()` (`GZIPInputStream` or `InflaterInputStream`) and wraps reading in a byte-counting loop. If decoded bytes exceed 2 MB (`2,097,152` bytes), immediately aborts and throws `ResponseTooLargeException`.
  - Enforces a 15-second total timeout envelope across all redirect hops and socket reads.
  - Validates `Content-Type` headers before reading payloads, rejecting binary or unparseable formats.
* **Why it matters:** Prevents SSRF redirects to cloud metadata services, protects against gzip compression bombs that exhaust heap memory, and prevents slow-drip resource exhaustion attacks.

### 3. `IpBlocklist.java`
* **Purpose:** Deterministic bitmask evaluation of IP addresses against restricted networks.
* **Mechanism:**
  - Pre-computes `BigInteger` network and netmask values for 20+ CIDR blocks from Section 9.1 (A3).
  - Inspects `InetAddress.getAddress()` raw byte arrays.
  - Specifically detects IPv4-mapped IPv6 addresses (`::ffff:x.x.x.x`), unwraps the trailing 4 bytes into an IPv4 address, and runs them through the full IPv4 blocklist.
  - Evaluates addresses independently of standard JDK helpers like `isSiteLocalAddress()` (which fail to recognize Carrier-Grade NAT `100.64.0.0/10`, documentation ranges, or NAT64 `64:ff9b::/96`).
* **Why it matters:** Guarantees that no internal, loopback, link-local, carrier-grade NAT, or multicast address can be reached by outbound requests.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q1: What is DNS rebinding?
**Answer:** DNS rebinding is a Time-of-Check to Time-of-Use (TOCTOU) vulnerability where an attacker configures a malicious DNS server with a TTL of 0 or 1 second. On the initial validation check, the DNS server returns a benign public IP address (e.g. `93.184.216.34`), passing the security filter. When the application then connects, the underlying HTTP client resolves the domain a second time, and the attacker's DNS server now responds with a private IP (e.g. AWS metadata `169.254.169.254` or `127.0.0.1`), allowing the attacker to access internal infrastructure.

### Q2: Why isn't a pre-check lookup enough?
**Answer:** A pre-check lookup only validates the IP address returned during the check. If the HTTP client library performs its own independent DNS resolution during socket connection, the IP address used for the connection can differ from the pre-checked IP due to DNS rebinding or round-robin rotation. The only secure solution is validating the IP at connection time and forcing the HTTP client to connect directly to the validated IP without re-resolving.

### Q3: Why reject if ANY address is private?
**Answer:** Modern domains often have multiple A/AAAA records (round-robin DNS). If a domain returns one public IP and one private IP, an application that only checks the first IP or allows the connection if at least one IP is public is vulnerable: if connection to the public IP fails or times out, the HTTP client will fail over to the private IP. Rejecting the request if *any* resolved address is private prevents split-brain and fallback exploits.

### Q4: Why manual redirects?
**Answer:** Automatic redirect handling in standard HTTP clients bypasses application-level security controls. A public, legitimate URL could respond with an HTTP 302 redirecting to `http://169.254.169.254/latest/meta-data/` or downgrade an HTTPS session to plain HTTP. By disabling automatic redirects, every single hop is intercepted, checked for redirect loop limits (maximum 3 hops), checked against HTTPS-to-HTTP downgrade, and independently re-validated through `UrlPolicy` and `ValidatingDnsResolver`.

---

## 4. Break-It-on-Purpose Check
- **Experiment:** If the `169.254.0.0/16` check is removed from `IpBlocklist`, or if an endpoint returns a redirect to `http://169.254.169.254/latest/meta-data/`:
  - `SafeHttpClientWireMockTest.shouldBlockRedirectToInternalIp` immediately fails.
  - `MockCompetitorManualCheckIT.redirectInternalBlocked` immediately fails against the live mock competitor container.
