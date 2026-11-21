package com.marketscout.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LoginRateLimiter {

    private final ConcurrentHashMap<String, Bucket> ipEmailBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Bucket> ipBuckets = new ConcurrentHashMap<>();

    private static final int IP_EMAIL_CAPACITY = 5;
    private static final int IP_CAPACITY = 20;

    public void checkLoginRateLimit(String ip, String email) {
        String safeIp = (ip == null || ip.isBlank()) ? "unknown" : ip.trim();
        String safeEmail = (email == null || email.isBlank()) ? "unknown" : email.trim().toLowerCase();

        Bucket ipBucket = ipBuckets.computeIfAbsent(safeIp, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(IP_CAPACITY)
                                .refillGreedy(IP_CAPACITY, Duration.ofMinutes(1))
                                .build())
                        .build()
        );

        if (!ipBucket.tryConsume(1)) {
            throw new RateLimitExceededException("Too many login attempts from this IP address. Please wait.", 60);
        }

        String ipEmailKey = safeIp + ":" + safeEmail;
        Bucket ipEmailBucket = ipEmailBuckets.computeIfAbsent(ipEmailKey, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(IP_EMAIL_CAPACITY)
                                .refillGreedy(IP_EMAIL_CAPACITY, Duration.ofMinutes(1))
                                .build())
                        .build()
        );

        if (!ipEmailBucket.tryConsume(1)) {
            throw new RateLimitExceededException("Too many login attempts for this account. Please wait.", 60);
        }
    }
}
