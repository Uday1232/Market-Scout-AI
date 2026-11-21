package com.marketscout.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTest {

    @Test
    @DisplayName("Limits login attempts to 5 per minute per IP+email")
    void limitsPerIpAndEmail() {
        LoginRateLimiter rateLimiter = new LoginRateLimiter();
        String ip = "192.168.1.10";
        String email = "target@example.com";

        for (int i = 0; i < 5; i++) {
            assertThatCode(() -> rateLimiter.checkLoginRateLimit(ip, email))
                    .doesNotThrowAnyException();
        }

        assertThatThrownBy(() -> rateLimiter.checkLoginRateLimit(ip, email))
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    @DisplayName("Limits login attempts to 20 per minute per IP across different emails")
    void limitsPerIp() {
        LoginRateLimiter rateLimiter = new LoginRateLimiter();
        String ip = "192.168.1.50";

        for (int i = 0; i < 20; i++) {
            String email = "user" + i + "@example.com";
            assertThatCode(() -> rateLimiter.checkLoginRateLimit(ip, email))
                    .doesNotThrowAnyException();
        }

        assertThatThrownBy(() -> rateLimiter.checkLoginRateLimit(ip, "user21@example.com"))
                .isInstanceOf(RateLimitExceededException.class);
    }
}
