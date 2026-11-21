package com.marketscout.crawl.dto;

import java.time.Instant;
import java.util.UUID;

public record JobStatusResponse(
        UUID jobId,
        UUID urlId,
        String status,
        String kind,
        int attempts,
        int maxAttempts,
        String lastErrorCode,
        Instant runAt,
        Instant createdAt,
        Instant finishedAt,
        String urlStatus
) {}
