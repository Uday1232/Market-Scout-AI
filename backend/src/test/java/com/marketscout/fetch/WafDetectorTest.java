package com.marketscout.fetch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WafDetectorTest {

    private final WafDetector detector = new WafDetector();

    @Test
    @DisplayName("Should detect Cloudflare 403 challenge via cf-ray header")
    void shouldDetectCloudflareCfRayHeader() {
        var headers = Map.of("cf-ray", List.of("8b123456789-IAD"), "server", List.of("cloudflare"));
        var result = detector.detect(403, headers, "<html>Access denied</html>");
        assertThat(result.blocked()).isTrue();
    }

    @Test
    @DisplayName("Should detect Cloudflare challenge page title")
    void shouldDetectChallengeTitle() {
        String body = "<html><head><title>Just a moment...</title></head><body>Verify you are human</body></html>";
        var result = detector.detect(403, Map.of(), body);
        assertThat(result.blocked()).isTrue();
    }

    @Test
    @DisplayName("Should detect Attention Required title on 503")
    void shouldDetectAttentionRequiredOn503() {
        String body = "<html><head><title>Attention Required! | Cloudflare</title></head><body>DDoS protection</body></html>";
        var result = detector.detect(503, Map.of(), body);
        assertThat(result.blocked()).isTrue();
    }

    @Test
    @DisplayName("Should respect Retry-After on 429")
    void shouldExtractRetryAfterOn429() {
        var headers = Map.of("Retry-After", List.of("120"));
        var result = detector.detect(429, headers, "Too many requests");
        assertThat(result.blocked()).isTrue();
        assertThat(result.retryAfterSeconds()).isEqualTo(120);
    }

    @Test
    @DisplayName("Should return clean status for normal 200 response")
    void shouldNotFlagCleanResponse() {
        var result = detector.detect(200, Map.of("Content-Type", List.of("text/html")), "<html><body>Welcome to Pricing</body></html>");
        assertThat(result.blocked()).isFalse();
        assertThat(result.retryAfterSeconds()).isNull();
    }

    @Test
    @DisplayName("Should handle null or empty headers and body gracefully")
    void shouldHandleNullHeadersAndBody() {
        var r1 = detector.detect(200, null, null);
        assertThat(r1.blocked()).isFalse();

        var r2 = detector.detect(403, null, "");
        assertThat(r2.blocked()).isFalse();
    }

    @Test
    @DisplayName("Should detect cf-mitigated and cf-chl-bypass headers")
    void shouldDetectAdditionalCloudflareHeaders() {
        var r1 = detector.detect(403, Map.of("cf-mitigated", List.of("challenge")), null);
        assertThat(r1.blocked()).isTrue();

        var r2 = detector.detect(503, Map.of("cf-chl-bypass", List.of("1")), null);
        assertThat(r2.blocked()).isTrue();
    }

    @Test
    @DisplayName("Should handle non-numeric Retry-After header")
    void shouldHandleNonNumericRetryAfter() {
        var headers = Map.of("Retry-After", List.of("Wed, 21 Oct 2026 07:28:00 GMT"));
        var result = detector.detect(429, headers, "Rate limited");
        assertThat(result.blocked()).isTrue();
        assertThat(result.retryAfterSeconds()).isNull();
    }
}
