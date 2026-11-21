package com.marketscout.alert;

import com.marketscout.security.RateLimitExceededException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AlertChannelTestRateLimiter {

    private final ConcurrentHashMap<UUID, Bucket> workspaceBuckets = new ConcurrentHashMap<>();
    private static final int CAPACITY = 3;

    public void checkRateLimit(UUID workspaceId) {
        if (workspaceId == null) return;

        Bucket bucket = workspaceBuckets.computeIfAbsent(workspaceId, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(CAPACITY)
                                .refillGreedy(CAPACITY, Duration.ofMinutes(1))
                                .build())
                        .build()
        );

        if (!bucket.tryConsume(1)) {
            throw new RateLimitExceededException("Rate limit exceeded for webhook testing (maximum 3 tests per minute per workspace)", 60);
        }
    }
}
