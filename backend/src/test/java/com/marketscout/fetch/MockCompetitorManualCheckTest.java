package com.marketscout.fetch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockCompetitorManualCheckTest {

    private static final String MOCK_BASE = "http://127.0.0.1:4000";
    private static final String MOCK_TOKEN = "change-me";

    private SafeHttpClient allowedClient;
    private SafeHttpClient blockedClient;
    private final WafDetector wafDetector = new WafDetector();

    @BeforeEach
    void setUp() throws IOException, InterruptedException {
        setMockScenario("reset");

        Set<String> allowedHosts = Set.of("127.0.0.1:4000", "127.0.0.1");
        UrlPolicy allowedPolicy = new UrlPolicy(false, allowedHosts);
        ValidatingDnsResolver allowedResolver = new ValidatingDnsResolver(new IpBlocklist(), allowedHosts, null);
        allowedClient = new SafeHttpClient(allowedPolicy, allowedResolver, "https://marketscout.local/bot");

        UrlPolicy unallowedPolicy = new UrlPolicy(false, Set.of());
        ValidatingDnsResolver unallowedResolver = new ValidatingDnsResolver(new IpBlocklist(), Set.of(), null);
        blockedClient = new SafeHttpClient(unallowedPolicy, unallowedResolver, "https://marketscout.local/bot");
    }

    @AfterEach
    void tearDown() throws IOException, InterruptedException {
        setMockScenario("reset");
        if (allowedClient != null) allowedClient.close();
        if (blockedClient != null) blockedClient.close();
    }

    @Test
    @DisplayName("Manual Gate 1: Fetch mock /pricing with allowlist succeeds")
    void fetchPricingWithAllowlistSucceeds() {
        FetchResult result = allowedClient.fetch(MOCK_BASE + "/pricing");
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(result.contentType()).contains("text/html");
        assertThat(result.body()).contains("Starter").contains("Pro").contains("$49");
    }

    @Test
    @DisplayName("Manual Gate 2: waf-block returns 403 and WafDetector flags it")
    void wafBlockDetected() throws IOException, InterruptedException {
        setMockScenario("waf-block");
        FetchResult result = allowedClient.fetch(MOCK_BASE + "/pricing");
        assertThat(result.statusCode()).isEqualTo(403);

        var waf = wafDetector.detect(result.statusCode(), result.headers(), result.body());
        assertThat(waf.blocked()).isTrue();
    }

    @Test
    @DisplayName("Manual Gate 3: redirect-internal redirects to 169.254.169.254 and is blocked")
    void redirectInternalBlocked() throws IOException, InterruptedException {
        setMockScenario("redirect-internal");
        assertThatThrownBy(() -> allowedClient.fetch(MOCK_BASE + "/pricing"))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Manual Gate 4: Fetch without allowlist is blocked immediately")
    void fetchWithoutAllowlistBlocked() {
        assertThatThrownBy(() -> blockedClient.fetch(MOCK_BASE + "/pricing"))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("forbidden");
    }

    private void setMockScenario(String step) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(MOCK_BASE + "/__control/scenario"))
            .header("Content-Type", "application/json")
            .header("X-Mock-Token", MOCK_TOKEN)
            .POST(HttpRequest.BodyPublishers.ofString("{\"step\":\"" + step + "\"}"))
            .build();
        client.send(request, HttpResponse.BodyHandlers.discarding());
    }
}
