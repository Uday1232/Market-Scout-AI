package com.marketscout.fetch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookUrlPolicyTest {

    private final WebhookUrlPolicy policy = new WebhookUrlPolicy();

    @ParameterizedTest(name = "Valid webhook URL: {0}")
    @ValueSource(strings = {
        "https://hooks.slack.com/services/TEST/TOKEN/MOCK123",
        "https://discord.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz_123456789",
        "https://discordapp.com/api/webhooks/123456789012345678/abcdefghijklmnopqrstuvwxyz_123456789"
    })
    @DisplayName("Should accept approved Slack and Discord webhook patterns")
    void shouldAcceptApprovedWebhooks(String url) {
        URI uri = policy.validate(url);
        assertThat(uri).isNotNull();
        assertThat(uri.getScheme()).isEqualTo("https");
    }

    @ParameterizedTest(name = "Rejected webhook URL: {0}")
    @ValueSource(strings = {
        "https://hooks.slack.com.evil.io/services/T00/B00/X00",
        "https://discord.com.evil.io/api/webhooks/123/token",
        "https://discordapp.com.evil.io/api/webhooks/123/token",
        "https://evil-hooks.slack.com/services/123",
        "http://hooks.slack.com/services/T00/B00/X00",
        "https://hooks.slack.com/api/chat.postMessage",
        "https://discord.com/channels/123/456",
        "https://hooks.slack.com:8443/services/123",
        "https://user:pass@hooks.slack.com/services/123",
        "https://example.com/webhook"
    })
    @DisplayName("Should reject look-alikes, non-HTTPS, or path prefix mismatches")
    void shouldRejectUnapprovedWebhooks(String url) {
        assertThatThrownBy(() -> policy.validate(url))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Should reject blank, backslash, or malformed webhook URLs")
    void shouldRejectMalformedWebhookUrls() {
        assertThatThrownBy(() -> policy.validate(null))
            .isInstanceOf(UrlBlockedException.class);
        assertThatThrownBy(() -> policy.validate("   "))
            .isInstanceOf(UrlBlockedException.class);
        assertThatThrownBy(() -> policy.validate("https://hooks.slack.com\\services/123"))
            .isInstanceOf(UrlBlockedException.class);
        assertThatThrownBy(() -> policy.validate("https:///services/123"))
            .isInstanceOf(UrlBlockedException.class);
        assertThatThrownBy(() -> policy.validate("https://hooks.slack.com"))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Should support custom allowed hosts in WebhookUrlPolicy")
    void shouldSupportCustomAllowedHosts() {
        WebhookUrlPolicy customPolicy = new WebhookUrlPolicy(java.util.Set.of("localhost:8443", "internal-webhook"));
        URI uri = customPolicy.validate("https://localhost:8443/services/alert");
        assertThat(uri).isNotNull();

        assertThatThrownBy(() -> customPolicy.validate("https://unauthorized.com/services/alert"))
            .isInstanceOf(UrlBlockedException.class);
        assertThatThrownBy(() -> customPolicy.validate("https://localhost:8443/wrong-path"))
            .isInstanceOf(UrlBlockedException.class);
    }
}
