package com.marketscout.crawl.dto;

import java.time.Instant;
import java.util.UUID;

public record JobResponse(
        UUID jobId,
        UUID urlId,
        String status,
        String kind,
        Instant runAt,
        Instant createdAt
) {}
