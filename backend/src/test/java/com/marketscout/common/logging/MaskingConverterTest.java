package com.marketscout.common.logging;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MaskingConverterTest {

    @Test
    void masksBearerTokens() {
        String input = "Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0";
        String masked = MaskingConverter.mask(input);
        assertThat(masked).doesNotContain("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9");
        assertThat(masked).contains("***REDACTED***");
    }

    @Test
    void masksPasswordsAndSecrets() {
        String input = "user logged in with password: SuperSecretPassword123 and token='my-token-456'";
        String masked = MaskingConverter.mask(input);
        assertThat(masked).doesNotContain("SuperSecretPassword123");
        assertThat(masked).doesNotContain("my-token-456");
        assertThat(masked).contains("***REDACTED***");
    }

    @Test
    void masksSlackAndDiscordWebhookUrls() {
        String slack = "Sent alert to https://hooks.slack.com/services/TEST/TOKEN/MOCK123 successfully";
        String discord = "Sent alert to https://discord.com/api/webhooks/1234567890/abcdefghijklmnopqrstuvwxyz successfully";

        assertThat(MaskingConverter.mask(slack))
                .doesNotContain("MOCK123")
                .contains("https://hooks.slack.com/services/***REDACTED***");

        assertThat(MaskingConverter.mask(discord))
                .doesNotContain("abcdefghijklmnopqrstuvwxyz")
                .contains("https://discord.com/api/webhooks/***REDACTED***");
    }

    @Test
    void masksCookieHeaders() {
        String input = "Cookie: __Host-ms_session=secret_session_token_12345";
        String masked = MaskingConverter.mask(input);
        assertThat(masked).doesNotContain("secret_session_token_12345");
        assertThat(masked).contains("Cookie: ***REDACTED***");
    }
}
