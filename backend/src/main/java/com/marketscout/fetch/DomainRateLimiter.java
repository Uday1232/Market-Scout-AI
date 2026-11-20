package com.marketscout.fetch;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DomainRateLimiter {

    private final Clock clock;
    private final Duration minInterval;
    private final Map<String, Long> lastAccessTimes = new ConcurrentHashMap<>();

    public DomainRateLimiter(Clock clock, Duration minInterval) {
        this.clock = clock;
        this.minInterval = minInterval != null ? minInterval : Duration.ofSeconds(5);
    }

    public void acquire(String domain) throws InterruptedException {
        if (domain == null || minInterval.isZero() || minInterval.isNegative()) {
            return;
        }

        String key = domain.toLowerCase(Locale.ROOT).trim();
        long requiredIntervalMs = minInterval.toMillis();

        synchronized (lastAccessTimes) {
            long now = clock.millis();
            Long last = lastAccessTimes.get(key);
            if (last != null) {
                long elapsed = now - last;
                long waitTime = requiredIntervalMs - elapsed;
                if (waitTime > 0) {
                    Thread.sleep(waitTime);
                }
            }
            lastAccessTimes.put(key, clock.millis());
        }
    }
}
