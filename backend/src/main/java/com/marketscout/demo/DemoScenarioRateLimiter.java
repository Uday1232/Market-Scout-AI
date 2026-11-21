package com.marketscout.demo;

import com.marketscout.security.RateLimitExceededException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class DemoScenarioRateLimiter {

    private static final int CAPACITY = 5;
    private static final Duration DURATION = Duration.ofMinutes(10);
    private volatile Bucket globalBucket;

    public DemoScenarioRateLimiter() {
        this.globalBucket = buildBucket();
    }

    private Bucket buildBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(CAPACITY)
                        .refillGreedy(CAPACITY, DURATION)
                        .build())
                .build();
    }

    public void checkRateLimit() {
        if (!globalBucket.tryConsume(1)) {
            throw new RateLimitExceededException("Demo scenario limit reached (maximum 5 runs per 10 minutes). Please try again shortly.", 120);
        }
    }

    public void reset() {
        this.globalBucket = buildBucket();
    }
}
