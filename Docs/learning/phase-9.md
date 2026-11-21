# Phase 9: Alerts & Notification Delivery — Learning Walkthrough

## 1. Overview & Mechanics
Phase 9 implements the outbound alert notification subsystem in MarketScout AI under package `com.marketscout.alert`. When a price change event is confirmed (either automatically by consensus or manually through the review workflow), notifications are reliably delivered to configured Slack and Discord webhooks without leaking internal secrets, following SSRF-vulnerable redirects, or exposing users to mention injection.

The architecture adheres strictly to all project security and reliability rules:
- **Rule S1 & S2 (SSRF & Safe HTTP):** Webhook dispatch goes strictly through `SafeHttpClient.postJson`. Redirects are disabled (a 302 redirect is never followed). Webhook hosts and path prefixes are validated both when saved and right before dispatch.
- **Rule S4 (No Secrets Stored or Logged in Plaintext):** Webhook URLs are encrypted at rest using AES-256-GCM. Log output records only `deliveryId` and HTTP status codes; full webhook URLs or tokens are never logged or returned in API responses.
- **Rule S5 & S6 (Scraped Text is Untrusted):** Competitor names and change summaries originate from scraped web content. `MessageSanitizer` strips control characters, defangs URLs/markdown links, escapes Slack formatting characters, and neutralizes `@everyone`, `@here`, and `<@...>` mentions. Discord payloads strictly send `"allowed_mentions": { "parse": [] }`.
- **Rule A3 (Outbox Over External Message Brokers):** Reliable delivery uses the PostgreSQL database outbox table `alert_deliveries` with `FOR UPDATE SKIP LOCKED`. No Redis, RabbitMQ, or Kafka.

---

### The Core Systems

1. **At-Rest Webhook Encryption (`CryptoService`):**
   - Encrypts webhook URLs using **AES-256-GCM** with a fresh, cryptographically secure 12-byte nonce per encryption generated via `SecureRandom`.
   - **Stored Binary Wire Format:** `[1-byte keyId length][keyId in UTF-8][12-byte IV nonce][ciphertext + 128-bit GCM tag]`.
   - **Key Rotation Support:** Stores a dictionary of historical keys (`app.encryption.previous-keys`). When decrypting, the payload's `keyId` selects the correct key. New encryptions always use the active key (`app.encryption.key-id`).
   - **Tamper Detection:** AES-GCM provides authenticated encryption. Any modification to the ciphertext, tag, or nonce throws a `CryptoException` on decryption.

2. **Transactional Outbox (`DatabaseAlertOutbox`):**
   - Replaces the Phase 6 stub `NoOpAlertOutbox`.
   - When a `ChangeEvent` transitions to `CONFIRMED`, `AlertOutbox.enqueue(event)` executes in the **same database transaction**.
   - Queries all enabled channels in the event's workspace whose `min_severity` threshold is met (`severityRank(channel.min_severity) <= severityRank(event.severity)`).
   - Inserts rows into `alert_deliveries` with status `PENDING`.
   - **Idempotency:** A PostgreSQL unique constraint on `(change_event_id, channel_id)` paired with `ON CONFLICT DO NOTHING` guarantees that re-running event confirmation never creates duplicate deliveries.

3. **Asynchronous Polling Dispatcher (`AlertDispatcher`):**
   - Runs on a scheduled timer (`app.alert.dispatch-interval-ms`, default 5s).
   - Claims due pending deliveries in batches using PostgreSQL `FOR UPDATE SKIP LOCKED` (`WHERE status = 'PENDING' AND next_attempt_at <= NOW()`).
   - For each delivery, increments attempt count, decrypts the webhook URL, re-checks `WebhookUrlPolicy`, builds the sanitized payload, and dispatches via `SafeHttpClient.postJson`.
   - **Delivery Outcome Handling:**
     - `2xx`: Marks status `SENT`, records `sent_at = NOW()`, clears errors.
     - `3xx` or `4xx` (except 429): Permanent failure. Marks `FAILED` immediately with `HTTP_{status}` (no retry). Webhook endpoints returning 302 redirects are not followed.
     - `429`, `5xx`, or timeout/network error: Transient failure. Retries with exponential backoff:
       - Attempt 1: retry in 30 seconds
       - Attempt 2: retry in 2 minutes
       - Attempt 3: retry in 10 minutes
       - Attempt 4: retry in 1 hour
       - Attempt 5: permanently failed (`MAX_ATTEMPTS_EXCEEDED` or `HTTP_{status}`).
   - **Strict Logging Policy:** Emits only `deliveryId` and status code (`Alert delivery processed: deliveryId=..., status=...`). Never logs URLs, tokens, or scraped content.

4. **Mention & Format Injection Defense (`MessageSanitizer`):**
   - Removes ASCII/Unicode control characters (`[\u0000-\u001F\u007F-\u009F]`).
   - Truncates competitor names (100 chars) and change summaries (1000 chars) to prevent payload inflation denial of service.
   - Neutralizes ping and broadcast mentions:
     - `@everyone` $\to$ `@`\u200B`everyone`
     - `@here` $\to$ `@`\u200B`here`
     - `<!channel>` $\to$ `<!`\u200B`channel>`
     - `<@...>` and `<#...>` mention syntax defanged by zero-width space insertion.
   - Defangs raw URLs (`https://...` $\to$ `hxxps://...`) and strips markdown link syntax `[text](url)` to prevent scraped competitor text from tricking chat users into clicking phishing links.
   - Escapes Slack delimiter characters `&`, `<`, and `>`.
   - Discord payloads explicitly set `"allowed_mentions": { "parse": [] }`, instructing Discord servers to reject parsing user or role pings even if raw mention text reached the server.

5. **Alert Channel CRUD & Workspace Protection (`AlertChannelService`):**
   - Manages Slack and Discord webhook channels under `/api/v1/alert-channels`.
   - **Role Check:** `ADMIN` required for create, update, delete, and test; `VIEWER` and `ADMIN` allowed for list. Mutating attempts in demo workspaces are rejected (`403 Forbidden`).
   - **Quota Check:** Maximum of 5 alert channels per workspace (`422 LIMIT_EXCEEDED`).
   - **SSRF Policy:** Webhook URLs must be valid HTTPS, use port 443, and target approved hosts (`hooks.slack.com/services/*`, `discord.com/api/webhooks/*`, `discordapp.com/api/webhooks/*`). Look-alike domains like `hooks.slack.com.evil.io` are blocked (`422 URL_BLOCKED`).
   - **Masking:** API responses return `maskedWebhookUrl` (`hooks.slack.com/...1234`) and `webhookHost`. The plaintext URL or decrypted token is never returned.
   - **Sample Test:** `POST /api/v1/alert-channels/{id}/test` sends a fixed sample card, rate-limited via Bucket4j to 3 test requests per minute per workspace (`429 RATE_LIMITED`).
   - **Audit Log:** Mutating operations (`CREATE`, `UPDATE`, `DELETE`, `TEST`) write audit log records with actor and client IP.

---

## 2. Walkthrough of the Three Riskiest Files

### 1. `CryptoService.java`
**Why it is risky:** All external webhook credentials (Slack tokens, Discord webhook keys) are encrypted and decrypted by this service. Any cryptographic mistake—such as reusing an initialization vector (IV/nonce) with AES-GCM or failing to verify authentication tags—would destroy confidentiality across the entire system.

```java
// Block A: Secure IV generation and AES-GCM encryption
byte[] iv = new byte[GCM_IV_LENGTH]; // 12 bytes = 96 bits
secureRandom.nextBytes(iv);

Cipher cipher = Cipher.getInstance(ALGORITHM);
cipher.init(Cipher.ENCRYPT_MODE, currentKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
```
*Explanation:* AES-GCM requires a 96-bit nonce that must never repeat for a given key. A fresh 12-byte random nonce is generated for every single `encrypt()` call using a cryptographic `SecureRandom`. The GCM authentication tag length is set to 128 bits (`GCM_TAG_LENGTH = 128`) to prevent forgery.

```java
// Block B: Binary envelope serialization with keyId prefix
byte[] keyIdBytes = currentKeyId.getBytes(StandardCharsets.UTF_8);
if (keyIdBytes.length > 255) {
    throw new IllegalStateException("Key ID too long");
}

byte[] result = new byte[1 + keyIdBytes.length + iv.length + ciphertext.length];
result[0] = (byte) keyIdBytes.length;
System.arraycopy(keyIdBytes, 0, result, 1, keyIdBytes.length);
System.arraycopy(iv, 0, result, 1 + keyIdBytes.length, iv.length);
System.arraycopy(ciphertext, 0, result, 1 + keyIdBytes.length + iv.length, ciphertext.length);
return result;
```
*Explanation:* Webhook URLs stored in PostgreSQL must be decryptable even after encryption key rotation. The serialized byte array packs the key identifier alongside the IV and ciphertext. The first byte encodes the length of the `keyId` string, followed by the UTF-8 key ID bytes, the 12-byte IV, and finally the combined ciphertext and tag.

```java
// Block C: Decryption and authentication tag verification
try {
    Cipher cipher = Cipher.getInstance(ALGORITHM);
    cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
    byte[] decrypted = cipher.doFinal(encryptedBytes, ciphertextOffset, ciphertextLen);
    return new String(decrypted, StandardCharsets.UTF_8);
} catch (AEADBadTagException e) {
    throw new CryptoException("Decryption failed: bad authentication tag (tampered or wrong key)", e);
}
```
*Explanation:* During decryption, AES-GCM mathematically verifies the 128-bit authentication tag over the ciphertext and nonce. If even a single bit of the ciphertext or IV was modified in the database, `AEADBadTagException` is thrown, catching tampering immediately.

---

### 2. `AlertDispatcher.java`
**Why it is risky:** This background worker executes external HTTP network calls on a timer. It handles concurrent worker claiming, retry state machines, rate-limiting backoffs, and strict prevention of data leakage.

```java
// Block A: Claiming due deliveries via FOR UPDATE SKIP LOCKED
Instant now = clock.instant();
List<UUID> dueIds = transactionTemplate.execute(status -> {
    String sql = """
            SELECT id FROM alert_deliveries
            WHERE status = 'PENDING' AND next_attempt_at <= ?
            ORDER BY next_attempt_at ASC
            LIMIT 20
            FOR UPDATE SKIP LOCKED
            """;
    return jdbcTemplate.query(
            sql,
            (rs, rowNum) -> rs.getObject("id", UUID.class),
            Timestamp.from(now)
    );
});
```
*Explanation:* Instead of maintaining in-memory job queues or introducing Redis, PostgreSQL row locking acts as the distributed queue. `FOR UPDATE SKIP LOCKED` locks only the selected rows and skips any deliveries currently being processed by another worker or pod, completely eliminating concurrency races and double-sends.

```java
// Block B: Decryption and send-time WebhookUrlPolicy re-check
String decryptedUrl;
try {
    decryptedUrl = cryptoService.decrypt(channel.getWebhookUrlEnc());
    webhookUrlPolicy.validate(decryptedUrl);
} catch (Exception e) {
    delivery.setStatus("FAILED");
    delivery.setLastErrorCode("URL_BLOCKED");
    deliveryRepository.save(delivery);
    log.info("Alert delivery processed: deliveryId={}, status={}", delivery.getId(), 422);
    return;
}
```
*Explanation:* Validating a webhook URL only at channel creation time is insufficient; database corruption, tampering, or misconfiguration could point the delivery at a malicious destination. The dispatcher decrypts and re-validates the destination URL against `WebhookUrlPolicy` immediately before opening a connection.

```java
// Block C: Deterministic retry backoff and permanent failure classification
if (statusCode >= 200 && statusCode < 300) {
    delivery.setStatus("SENT");
    delivery.setSentAt(clock.instant());
    delivery.setLastErrorCode(null);
} else if (statusCode >= 300 && statusCode < 500 && statusCode != 429) {
    delivery.setStatus("FAILED");
    delivery.setLastErrorCode("HTTP_" + statusCode);
} else {
    // 429, 5xx, or network/timeout (-1)
    String errorCode = statusCode == -1 ? "TIMEOUT" : "HTTP_" + statusCode;
    if (attempts >= 5) {
        delivery.setStatus("FAILED");
        delivery.setLastErrorCode(errorCode);
    } else {
        delivery.setStatus("PENDING");
        delivery.setNextAttemptAt(clock.instant().plus(getBackoffDuration(attempts)));
        delivery.setLastErrorCode(errorCode);
    }
}
```
*Explanation:* A webhook returning `302` or `404` indicates a permanent configuration error or redirect attempt; retrying it would spam dead endpoints or follow unverified locations. Conversely, `429` (rate limited), `5xx` (server error), or network timeouts indicate transient issues, triggering exponential backoff (30s, 2m, 10m, 1h) up to 5 attempts before marking the delivery permanently failed.

---

### 3. `MessageSanitizer.java`
**Why it is risky:** Scraped competitor websites are untrusted inputs. A malicious competitor could deliberately insert `@everyone`, `@here`, markdown links, or control characters into their pricing page tier names or descriptions to trigger mention spam or phishing attacks inside a customer's private Slack or Discord channels.

```java
// Block A: Zero-width space insertion to neutralize broadcast mentions
sanitized = sanitized.replaceAll("(?i)@everyone", "@\u200Beveryone");
sanitized = sanitized.replaceAll("(?i)@here", "@\u200Bhere");
sanitized = sanitized.replaceAll("(?i)<!channel>", "<!\u200Bchannel>");
sanitized = sanitized.replaceAll("(?i)<!here>", "<!\u200Bhere>");
sanitized = sanitized.replaceAll("(?i)<@([!&]?[0-9]+)>", "<@\u200B$1>");
sanitized = sanitized.replaceAll("(?i)<#([0-9]+)>", "<#\u200B$1>");
```
*Explanation:* Slack and Discord parse mentions using special tokens like `@everyone` or `<@12345>`. By injecting an invisible Unicode zero-width space (`\u200B`) immediately after the `@` or `<!`, human readers still see the text as intended, but chat parsers do not trigger sound alerts or user notifications.

```java
// Block B: URL defanging and markdown link stripping
// Defang raw URLs: https:// -> hxxps://, http:// -> hxxp://
sanitized = sanitized.replaceAll("(?i)\\bhttps://", "hxxps://");
sanitized = sanitized.replaceAll("(?i)\\bhttp://", "hxxp://");

// Defang markdown links: [label](url) -> label (hxxp://...)
sanitized = sanitized.replaceAll("\\[([^\\]]+)\\]\\(([^\\)]+)\\)", "$1 ($2)");
```
*Explanation:* If a competitor changes their plan name to `[Click here to renew](https://evil-phishing.com)`, posting this directly into Slack or Discord could deceive an operator into clicking an untrusted URL. Defanging schemes to `hxxps://` and replacing markdown link syntax ensures only the verified application origin link (`APP_ORIGIN/changes/{id}`) is clickable.

---

## 3. Explain-It-Back Questions & Answers (Section 11.1)

### Question 1: What does the transactional outbox pattern guarantee over direct sending?
**Answer:**
Direct sending inside the request/crawling thread couples database state transitions to external third-party API availability. If a network blip occurs, or if Slack/Discord is experiencing an outage or rate-limiting:
1. **No Lost Alerts (Atomicity):** In the outbox pattern, the creation of `alert_deliveries` rows is part of the **exact same database transaction** that marks the change event as `CONFIRMED`. Either both succeed or both roll back. It is impossible for an event to be confirmed without its outbound delivery jobs being recorded.
2. **Crash Resilience:** If the application process crashes or is killed (`kill -9`) right after confirming an event, direct sending loses the alert entirely. With the outbox, the rows remain safely stored with `status = 'PENDING'` in PostgreSQL; when the application restarts, the dispatcher claims them and sends them.
3. **Decoupled Latency & Non-Blocking Execution:** The crawler or API handler does not block for 5–15 seconds waiting for external webhook HTTP handshakes.
4. **Guaranteed Retry with Exponential Backoff:** The outbox tracks `attempts`, `next_attempt_at`, and `last_error_code` durably on disk, allowing scheduled retries over hours without in-memory state.

---

### Question 2: Why must an AES-GCM nonce never repeat for the same key?
**Answer:**
AES-GCM (Galois/Counter Mode) combines counter mode encryption (AES-CTR) with polynomial authentication (GMAC):
1. **Loss of Confidentiality (Keystream Reuse):** In counter mode, the ciphertext is created by XORing the plaintext with an AES keystream generated from the key and nonce:
   $$C_1 = P_1 \oplus K_S(K, N)$$
   $$C_2 = P_2 \oplus K_S(K, N)$$
   If the nonce $N$ is reused with the same key $K$, the keystreams are identical. An attacker XORing the two ciphertexts cancels out the keystream:
   $$C_1 \oplus C_2 = P_1 \oplus P_2$$
   This immediately reveals the XOR difference between the two plaintexts, allowing an attacker to recover plaintexts using frequency analysis or known-plaintext attacks.
2. **Loss of Integrity & Total Key Recovery (GMAC Forgery):** In AES-GCM, the authentication tag is computed using the GHASH polynomial over the Galois field $GF(2^{128})$ keyed with an authentication key $H = \text{AES}_K(0)$. Reusing a nonce produces two authentication tags evaluated with the same mask. An adversary can solve the resulting polynomial equation to recover the GHASH key $H$, allowing them to forge valid authentication tags for arbitrary forged messages.
*Therefore, MarketScout AI generates a cryptographically random 96-bit nonce for every single encryption call, ensuring nonce uniqueness across billions of encryptions.*

---

## 4. Break It on Purpose Gate

> **Task:** Remove `"allowed_mentions": { "parse": [] }` from the Discord payload in `AlertMessageBuilder.java`. Run `mvn test -Dtest=AlertMessageBuilderTest`.

### Demonstration & Verification:
In `AlertMessageBuilderTest.java`:
```java
@Test
@DisplayName("Discord golden payload test: contains embeds and explicit allowed_mentions with empty parse list")
void discordPayloadContainsAllowedMentions() throws Exception {
    ChangeEvent event = new ChangeEvent();
    event.setId(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    event.setSummaryText("Price dropped by $10");
    event.setSeverity("HIGH");

    String json = messageBuilder.buildDiscordPayload(event, "Competitor Co", "https://app.marketscout.ai");

    JsonNode node = objectMapper.readTree(json);
    assertThat(node.has("allowed_mentions")).isTrue();
    assertThat(node.get("allowed_mentions").has("parse")).isTrue();
    assertThat(node.get("allowed_mentions").get("parse").isEmpty()).isTrue();
}
```
If `payload.put("allowed_mentions", Map.of("parse", List.of()));` is removed from `AlertMessageBuilder.java`:
- `node.has("allowed_mentions")` returns `false`.
- `AlertMessageBuilderTest.discordPayloadContainsAllowedMentions` fails immediately with `AssertionError: Expecting value to be true but was false`.
- The build is blocked, preventing any Discord payloads from omitting mention isolation.
