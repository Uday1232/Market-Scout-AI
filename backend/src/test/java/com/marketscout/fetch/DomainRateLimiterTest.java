package com.marketscout.fetch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class DomainRateLimiterTest {

    @Test
    @DisplayName("Should allow immediate execution when minInterval is zero")
    void shouldAllowImmediateWhenIntervalZero() throws InterruptedException {
        Clock clock = Clock.systemUTC();
        DomainRateLimiter limiter = new DomainRateLimiter(clock, Duration.ZERO);

        long start = System.currentTimeMillis();
        limiter.acquire("example.com");
        limiter.acquire("example.com");
        long duration = System.currentTimeMillis() - start;

        assertThat(duration).isLessThan(200);
    }

    @Test
    @DisplayName("Should throttle requests to same domain when interval is configured")
    void shouldThrottleSameDomain() throws InterruptedException {
        Clock clock = Clock.systemUTC();
        DomainRateLimiter limiter = new DomainRateLimiter(clock, Duration.ofMillis(100));

        limiter.acquire("example.com");
        long start = System.currentTimeMillis();
        limiter.acquire("example.com");
        long duration = System.currentTimeMillis() - start;

        assertThat(duration).isGreaterThanOrEqualTo(90);
    }

    @Test
    @DisplayName("Should handle null domain or negative interval gracefully")
    void shouldHandleNullDomain() throws InterruptedException {
        DomainRateLimiter limiter = new DomainRateLimiter(Clock.systemUTC(), Duration.ofSeconds(-1));
        limiter.acquire(null);
        limiter.acquire("example.com");
    }
}
