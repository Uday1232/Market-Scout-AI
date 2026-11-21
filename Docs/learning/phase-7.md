# Phase 7: Authentication, Workspaces, and Authorization — Learning Walkthrough

## 1. Overview & Mechanics
Phase 7 implements the authentication, multi-tenant isolation, and role-based access control (RBAC) foundation of MarketScout AI in packages `com.marketscout.security`, `com.marketscout.tenancy`, and `com.marketscout.common.audit`.

Per **Rule S3**, tenant isolation is uncompromising: `workspaceId` comes **only** from the authenticated principal (`AuthenticatedUser`). No controller or service method may ever accept or read `workspaceId` from a request body, path, or query parameter. Every repository query on tenant data scopes by `workspaceId`, and cross-tenant access attempts return `404 Not Found` (never `403 Forbidden`) to prevent tenant data enumeration.

### The Core Systems
1. **Password Hashing & Policy (`PasswordPolicy` & `Argon2PasswordEncoder`):**
   - Implements Argon2id hashing via Spring Security `Argon2PasswordEncoder` backed by BouncyCastle (`org.bouncycastle:bcprov-jdk18on:1.80`).
   - `PasswordPolicy` enforces length between 12 and 128 characters.
   - Strictly rejects common passwords from a known compromised dictionary (e.g., `password1234`, `admin12345678`) and passwords identical to the user's email address.

2. **Opaque Session Tokens & Cryptographic Protection (`SessionService`):**
   - Generates 32 bytes of cryptographically secure randomness via `SecureRandom`, encoded as base64url (~43 characters).
   - Only the raw token is returned to the user in the HTTP cookie.
   - **Zero plaintext tokens in the database:** Only the SHA-256 hex digest is persisted in the `sessions` table. A database breach or snapshot leak yields zero reusable session tokens.
   - Enforces a dual-expiry model evaluated using an injected `Clock`:
     - **Sliding expiry:** 12 hours from last activity (`expires_at = now + 12h`).
     - **Absolute expiry:** 7 days from creation (`created_at + 7d`).
   - Supports active revocation (`revokeSession`), bulk revocation on password change (`revokeAllForUser`), and scheduled cleanup of expired sessions.

3. **Secure Cookie Handling (`SessionCookieHelper`):**
   - Cookie name is `__Host-ms_session` when `SESSION_COOKIE_SECURE=true` (enforcing browser-level domain-locking and HTTPS requirements), falling back to `ms_session` for local HTTP development.
   - Configured with `HttpOnly` (inaccessible to JavaScript), `SameSite=Lax` (blocks top-level cross-site sub-requests), `Path=/`, and explicitly no `Domain` attribute (per `__Host-` cookie specification).

4. **Defense-in-Depth CSRF & Header Protection (`OriginCheckFilter`):**
   - Even with `SameSite=Lax` cookies, browser quirks or older clients could pose cross-site risks.
   - `OriginCheckFilter` intercepts all non-GET requests (`POST`, `PUT`, `PATCH`, `DELETE`) and enforces two strict checks:
     1. The `Origin` header must match configured `APP_ORIGIN` (or `Referer` if `Origin` is missing).
     2. The custom header `X-Requested-With: marketscout` must be present. Standard HTML `<form>` submissions cannot set custom headers without JavaScript, neutralizing cross-site POST attacks before reaching controllers.
   - Failure returns an immediate `403 Forbidden`.

5. **Principal-Based Authentication (`SessionAuthenticationFilter`):**
   - Runs before Spring Security's authorization filters.
   - Extracts the session cookie, hashes the value with SHA-256, validates expiration and revocation in `SessionService`, updates the sliding window, and constructs an `AuthenticatedUser` principal.
   - Assigns Spring Security authorities `ROLE_ADMIN` or `ROLE_VIEWER`.
   - Populates `SecurityContextHolder`. Controllers access the authenticated user via `@AuthenticationPrincipal AuthenticatedUser user`.

6. **Brute Force & Enumeration Protection (`AuthService` & `LoginRateLimiter`):**
   - Bucket4j in-memory token buckets rate-limit logins: 5 attempts/minute per IP+Email pair, and 20 attempts/minute per IP address. Exceeding limits returns `429 Too Many Requests`.
   - Account lockout: 5 consecutive failed logins lock the account for 15 minutes (`locked_until`).
   - Transactional safety: `AuthService.login` uses `@Transactional(noRollbackFor = {InvalidCredentialsException.class, AccountLockedException.class})` so failed attempt counters persist even when an exception is thrown.
   - Constant-time enumeration defense: If an email does not exist, a dummy Argon2id hash verification is executed against a pre-computed hash, preventing timing attacks that infer user existence. Both unknown emails and incorrect passwords return identical `401 Unauthorized` responses.

7. **Multi-Tenant Member Management (`MemberService` & `WorkspaceWriteGuard`):**
   - ADMINs can invite team members (`POST /api/v1/members`), generating a random one-time password (OTP) returned once.
   - Enforces last-admin protection: An ADMIN cannot delete themselves, nor can the last ADMIN in a workspace be deleted.
   - `WorkspaceWriteGuard` prevents write operations in demo workspaces (`demoWorkspace == true`), safeguarding sample data integrity.

8. **Auditing (`AuditLogger` & `ClientIpResolver`):**
   - Mutating actions (login, logout, password change, member creation/deletion) write immutable records to `audit_log`.
   - `ClientIpResolver` verifies peer IP against a configured CIDR allowlist of trusted reverse proxies before trusting `X-Forwarded-For`, preventing IP spoofing.
   - Audit details contain safe JSON metadata with zero passwords, tokens, or hashes.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `SessionService.java`
* **Purpose:** Manages the lifecycle of user sessions with high cryptographic rigor, dual sliding/absolute expiration, and database hashing.
* **Block-by-Block Walkthrough:**
  - **Token Generation (Lines 46–54):**
    ```java
    byte[] randomBytes = new byte[TOKEN_BYTE_LENGTH]; // 32 bytes = 256 bits
    secureRandom.nextBytes(randomBytes);
    String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    String tokenHash = hashToken(rawToken);
    ```
    - Generates 256 bits of cryptographically secure entropy.
    - Computes the SHA-256 hex digest (`hashToken`). Only `tokenHash` is written to Postgres.
  - **Dual Expiration Evaluation (Lines 94–105):**
    ```java
    Instant now = clock.instant();
    if (session.getRevokedAt() != null || session.getExpiresAt().isBefore(now)) {
        return Optional.empty();
    }
    Instant absoluteDeadline = session.getCreatedAt().plus(ABSOLUTE_EXPIRY);
    if (now.isAfter(absoluteDeadline)) {
        return Optional.empty();
    }
    ```
    - Rejects revoked sessions and sliding-expired sessions (`expires_at < now`).
    - Enforces a hard 7-day wall (`created_at + 7d`): active usage cannot keep a session alive indefinitely.
  - **Sliding Expiration Update (Lines 106–114):**
    - Extends `expires_at` to `min(now + 12h, absoluteDeadline)`.
    - Updates `last_active_at = now`.
  - **Session Invalidation (Lines 118–138):**
    - `revokeSession`: Sets `revoked_at = now` for the active token hash.
    - `revokeAllForUser`: Invalidate all active sessions for a user upon password change.
    - `cleanupExpiredSessions`: Scheduled job purging rows past their expiration window.
* **Why it matters:** Flawed session management leads directly to session hijacking, persistent replay attacks, or zombie sessions that survive password resets. Storing SHA-256 digests ensures that even complete database dumps do not compromise active sessions.

### 2. `SessionAuthenticationFilter.java`
* **Purpose:** Authenticates every incoming HTTP request statelessly by resolving session cookies into immutable `AuthenticatedUser` security contexts.
* **Block-by-Block Walkthrough:**
  - **Cookie Extraction (Lines 44–53):**
    - Inspects incoming cookies for `__Host-ms_session` (prod/secure) or `ms_session` (dev).
    - If neither is present, passes the request down the chain without an authenticated principal (unauthenticated requests will be denied by `SecurityFilterChain`).
  - **Session Validation & User Resolution (Lines 55–71):**
    - Validates token through `sessionService.validateSession(token)`.
    - If valid, fetches user and workspace entities.
    - Verifies that the user account is not locked (`locked_until == null || locked_until < now`).
  - **Principal & Authority Construction (Lines 72–85):**
    - Constructs `AuthenticatedUser(user.getId(), workspace.getId(), user.getRole(), workspace.isDemo())`.
    - Sets Spring Security authorities: `ROLE_ADMIN` or `ROLE_VIEWER`.
    - Binds an `AuthenticatedUserToken` into `SecurityContextHolder.getContext().setAuthentication(auth)`.
  - **Strict Principal Isolation Guarantee:**
    - Downstream handlers and services never touch HTTP cookies or request parameters to identify the caller; they only receive the verified `AuthenticatedUser` principal.
* **Why it matters:** This filter is the sole gateway between external HTTP requests and MarketScout's internal domain logic. Any bug in principal extraction or role assignment would undermine multi-tenant isolation across all system features.

### 3. `OriginCheckFilter.java`
* **Purpose:** Enforces origin verification and custom header requirements to prevent Cross-Site Request Forgery (CSRF).
* **Block-by-Block Walkthrough:**
  - **Safe Method Pass-Through (Lines 35–42):**
    - Inspects HTTP method. `GET`, `HEAD`, and `OPTIONS` bypass the origin check as they are idempotent by design.
  - **Origin Matching (Lines 44–62):**
    ```java
    String origin = request.getHeader("Origin");
    if (origin == null || origin.isBlank()) {
        origin = extractOriginFromReferer(request.getHeader("Referer"));
    }
    if (origin == null || !origin.equalsIgnoreCase(appOrigin)) {
        rejectForbidden(response, "Invalid or missing Origin header");
        return;
    }
    ```
    - Verifies that the initiating origin matches `APP_ORIGIN` exactly.
    - Rejects cross-origin POST/PUT/PATCH/DELETE requests from unauthorized sites.
  - **Custom Header Verification (Lines 64–72):**
    ```java
    String requestedWith = request.getHeader("X-Requested-With");
    if (!"marketscout".equalsIgnoreCase(requestedWith)) {
        rejectForbidden(response, "Missing or invalid X-Requested-With header");
        return;
    }
    ```
    - Requires `X-Requested-With: marketscout`.
    - Cross-origin `<form action="..." method="POST">` submissions from malicious sites cannot attach custom headers without CORS preflight authorization, neutralizing blind CSRF attacks.
  - **Standardized RFC 7807 Error Response (Lines 75–89):**
    - Emits a clean JSON response with `status: 403`, `title: "Forbidden"`, and `detail` message, hiding all internal stack traces.
* **Why it matters:** CSRF allows malicious third-party websites to forge state-changing requests using a victim's active session cookies. By validating both Origin and a custom header, CSRF is mathematically eliminated without requiring synchronized anti-CSRF form tokens.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Q1: Why hash session tokens in the database instead of storing them in plaintext?
**Answer:**
Session tokens are bearer credentials: anyone who possesses a valid token possesses the full permissions of the associated user.
- If tokens are stored in plaintext in the database:
  - Any SQL injection, database dump, backup leakage, read-only analytics replica exposure, or unauthorized DBA access immediately yields active, valid bearer tokens for all logged-in users.
  - An attacker could impersonate any user, including admins, without cracking any passwords.
- By hashing session tokens with SHA-256 before writing them to the database:
  - The database only ever holds one-way cryptographic digests.
  - Even if the entire `sessions` table is leaked, the attacker cannot reverse the SHA-256 hashes back into raw bearer tokens.
  - The raw token exists exclusively in the user's browser cookie and in transient memory during request processing.

### Q2: Why keep both `SameSite=Lax` cookie flags and an explicit `OriginCheckFilter`?
**Answer:**
Defense-in-depth requires that no single security control is a single point of failure:
1. **`SameSite=Lax` Limitations:**
   - Under `SameSite=Lax`, cookies are excluded on standard cross-site sub-requests (such as `<img>`, `<iframe>`, or cross-origin `fetch`), but they **are sent** on top-level cross-site navigations (e.g. following a link, or certain browser top-level POST window reloads in 2-minute Lax+POST windows in Chromium).
   - Some older browsers or embedded webviews do not properly implement or respect `SameSite`.
   - Browser bugs or specification shifts could inadvertently weaken cookie handling.
2. **`OriginCheckFilter` Guarantees:**
   - Verifies that any mutating HTTP verb (`POST`, `PUT`, `PATCH`, `DELETE`) originates strictly from our trusted domain (`APP_ORIGIN`).
   - Requires the custom `X-Requested-With: marketscout` header. Browsers will never send a custom header in a simple cross-origin `<form>` submission or link click; doing so triggers a CORS preflight `OPTIONS` check which our server does not allow.
Together, the two mechanisms form a fortress: `SameSite=Lax` prevents cookies from leaking in ambient requests, while `OriginCheckFilter` guarantees that even if a cookie were attached, the request is definitively verified as originating from our first-party UI.

### Q3: Why return `404 Not Found` instead of `403 Forbidden` for foreign tenant IDs?
**Answer:**
Returning `403 Forbidden` leaks confidential metadata:
- If requesting `/api/v1/members/uuid-123` returns `403 Forbidden`, the caller learns that:
  1. The resource `uuid-123` **actually exists** in the database.
  2. The resource belongs to another tenant or organization.
  This allows an authenticated attacker to iterate or guess resource IDs and discover the existence, activity, and volume of rival tenant records (resource enumeration / IDOR probing).
- In contrast, returning `404 Not Found`:
  - Enforces the principle of tenant containment: as far as Workspace A is concerned, Workspace B's data does not exist in the universe.
  - Probing foreign IDs reveals zero information about whether an ID is completely invalid or belongs to another tenant.
  - Every tenant repository query includes `workspaceId = :currentWorkspaceId`, ensuring nonexistent and foreign records produce the identical result: empty set -> `404 Not Found`.

---

## 4. Break-It-on-Purpose Check
- **Experiment:** Read `workspaceId` from a request query parameter or body instead of the authenticated principal:
  - In a vulnerable implementation, a controller method might declare:
    `@DeleteMapping("/members/{id}") public void deleteMember(@RequestParam UUID workspaceId, @PathVariable UUID id)`.
  - An attacker logged into Workspace A could invoke:
    `DELETE /api/v1/members/user-b-id?workspaceId=workspace-b-id`.
- **Enforced Security Protection:**
  - In MarketScout AI, `workspaceId` is **never** accepted from any request parameter. It is resolved exclusively from `AuthenticatedUser.workspaceId()` built by `SessionAuthenticationFilter`.
  - In `TenantIsolationIntegrationTest.tenantIsolation_crossWorkspaceMemberDelete_returns404`:
    - Workspace A attempts to delete a member belonging to Workspace B using Workspace B's member ID.
    - `MemberService.deleteMember(userA.workspaceId(), memberBId, userA.userId())` queries `userRepository.findByIdAndWorkspaceId(memberBId, workspaceAId)`.
    - The record is not found in Workspace A's partition.
    - The endpoint immediately aborts with `ResourceNotFoundException("Member not found")`, emitting an RFC 7807 `404 Not Found`.
  - In addition, `RouteSecurityMatrixTest` validates every Spring MVC endpoint in the application at test time to verify that every route is either explicitly public or secured with mandatory role checks.
