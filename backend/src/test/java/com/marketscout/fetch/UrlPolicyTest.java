package com.marketscout.fetch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UrlPolicyTest {

    private final UrlPolicy devPolicy = new UrlPolicy(false, Set.of("localhost:4000", "127.0.0.1:4000"));
    private final UrlPolicy prodPolicy = new UrlPolicy(true, Set.of());

    @ParameterizedTest(name = "SSRF Vector rejected: {0}")
    @ValueSource(strings = {
        "http://localhost/",
        "http://127.0.0.1/",
        "http://0.0.0.0/",
        "http://0/",
        "http://127.1/",
        "http://2130706433/",
        "http://0x7f000001/",
        "http://017700000001/",
        "http://[::1]/",
        "http://[::]/",
        "http://[::ffff:127.0.0.1]/",
        "http://10.0.0.1/",
        "http://172.16.0.1/",
        "http://172.31.255.255/",
        "http://192.168.1.1/",
        "http://169.254.169.254/",
        "http://[fd00:ec2::254]/",
        "http://[fc00::1]/",
        "http://[fe80::1]/",
        "http://100.64.0.1/",
        "http://198.18.0.1/",
        "http://224.0.0.1/",
        "http://metadata.google.internal/",
        "file:///etc/passwd",
        "gopher://example.com/",
        "ftp://example.com/",
        "javascript:alert(1)",
        "data:text/html,hi",
        "https://user:pass@example.com/",
        "https://example.com@127.0.0.1/",
        "https://exa%6dple.com@internal/",
        "https://example.com:8080/",
        "https://example.com:22/",
        "https://example.com\\malicious",
        "https://example.com/path%5Cwithbackslash"
    })
    @DisplayName("Should reject malicious or internal URLs in standard policy")
    void shouldRejectSsrfAndMalformedVectors(String url) {
        assertThatThrownBy(() -> prodPolicy.validate(url))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Should reject HTTP in production profile")
    void shouldRejectHttpInProd() {
        assertThatThrownBy(() -> prodPolicy.validate("http://example.com/pricing"))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("HTTPS only");
    }

    @Test
    @DisplayName("Should allow HTTP in dev profile")
    void shouldAllowHttpInDev() {
        var validated = devPolicy.validate("http://example.com/pricing");
        assertThat(validated.scheme()).isEqualTo("http");
        assertThat(validated.host()).isEqualTo("example.com");
        assertThat(validated.port()).isEqualTo(80);
    }

    @Test
    @DisplayName("Should allow dev override for host:port in SSRF_ALLOWED_PRIVATE_HOSTS")
    void shouldAllowDevAllowedPrivateHost() {
        var validated = devPolicy.validate("http://127.0.0.1:4000/pricing");
        assertThat(validated.host()).isEqualTo("127.0.0.1");
        assertThat(validated.port()).isEqualTo(4000);
    }

    @Test
    @DisplayName("Should strip fragments")
    void shouldStripFragment() {
        var validated = devPolicy.validate("https://example.com/pricing#pro-tier");
        assertThat(validated.normalizedUrl()).isEqualTo("https://example.com/pricing");
    }

    @Test
    @DisplayName("Should lowercase and IDN encode host")
    void shouldNormalizeHost() {
        var validated = devPolicy.validate("https://München.DE/pricing");
        assertThat(validated.host()).isEqualTo("xn--mnchen-3ya.de");
    }

    @Test
    @DisplayName("Should reject blank or null URLs")
    void shouldRejectBlankOrNull() {
        assertThatThrownBy(() -> devPolicy.validate(null))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("blank");
        assertThatThrownBy(() -> devPolicy.validate("   "))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("blank");
    }

    @Test
    @DisplayName("Should reject URL without scheme or host")
    void shouldRejectMissingSchemeOrHost() {
        assertThatThrownBy(() -> devPolicy.validate("//example.com/pricing"))
            .isInstanceOf(UrlBlockedException.class);
        assertThatThrownBy(() -> devPolicy.validate("https:///path"))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Should handle URL without path")
    void shouldHandleUrlWithoutPath() {
        var validated = devPolicy.validate("https://example.com");
        assertThat(validated.normalizedUrl()).isEqualTo("https://example.com/");
    }

    @Test
    @DisplayName("Should reject URL exceeding 2048 chars")
    void shouldRejectOverlongUrl() {
        String longUrl = "https://example.com/" + "a".repeat(2050);
        assertThatThrownBy(() -> devPolicy.validate(longUrl))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("2048");
    }
}
