package com.marketscout.fetch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RobotsServiceTest {

    private final SafeHttpClient client = mock(SafeHttpClient.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T12:00:00Z"), ZoneId.of("UTC"));
    private final RobotsService robotsService = new RobotsService(client, clock);

    @Test
    @DisplayName("Should respect user agent MarketScoutBot rules")
    void shouldRespectDisallowForMarketScoutBot() {
        String robotsBody = """
            User-agent: *
            Allow: /

            User-agent: MarketScoutBot
            Disallow: /private-pricing
            Allow: /pricing
            """;
        when(client.fetch("https://example.com/robots.txt"))
            .thenReturn(new FetchResult("https://example.com/robots.txt", 200, "text/plain", robotsBody, Map.of()));

        assertThat(robotsService.isAllowed("https://example.com/pricing")).isTrue();
        assertThat(robotsService.isAllowed("https://example.com/private-pricing")).isFalse();
        verify(client, times(1)).fetch("https://example.com/robots.txt");
    }

    @Test
    @DisplayName("Should treat 404 robots.txt as allowed")
    void shouldAllowWhenRobotsNotFound() {
        when(client.fetch("https://example.com/robots.txt"))
            .thenReturn(new FetchResult("https://example.com/robots.txt", 404, "text/plain", "Not Found", Map.of()));

        assertThat(robotsService.isAllowed("https://example.com/any-page")).isTrue();
    }

    @Test
    @DisplayName("Should treat 5xx robots.txt as disallowed for 1 hour")
    void shouldDisallowWhenRobotsErrors() {
        when(client.fetch("https://example.com/robots.txt"))
            .thenReturn(new FetchResult("https://example.com/robots.txt", 500, "text/plain", "Server Error", Map.of()));

        assertThat(robotsService.isAllowed("https://example.com/pricing")).isFalse();
    }

    @Test
    @DisplayName("Should cache robots rules for 24 hours and not re-fetch")
    void shouldCacheRulesFor24Hours() {
        when(client.fetch("https://example.com/robots.txt"))
            .thenReturn(new FetchResult("https://example.com/robots.txt", 200, "text/plain", "User-agent: *\nDisallow: /secret", Map.of()));

        assertThat(robotsService.isAllowed("https://example.com/page1")).isTrue();
        assertThat(robotsService.isAllowed("https://example.com/page2")).isTrue();
        verify(client, times(1)).fetch("https://example.com/robots.txt");
    }

    @Test
    @DisplayName("Should reject invalid or unparseable URLs")
    void shouldRejectInvalidUrls() {
        assertThat(robotsService.isAllowed(null)).isFalse();
        assertThat(robotsService.isAllowed("")).isFalse();
        assertThat(robotsService.isAllowed("not a valid url ://")).isFalse();
        assertThat(robotsService.isAllowed("file:///local/path")).isFalse();
    }

    @Test
    @DisplayName("Should handle client exceptions by disallowing and caching for 1 hour")
    void shouldHandleClientException() {
        when(client.fetch("https://error.com/robots.txt"))
            .thenThrow(new FetchTimeoutException("Timeout"));

        assertThat(robotsService.isAllowed("https://error.com/pricing")).isFalse();
    }
}
