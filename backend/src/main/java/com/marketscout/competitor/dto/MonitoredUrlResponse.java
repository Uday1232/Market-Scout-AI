package com.marketscout.competitor.dto;

import java.time.Instant;
import java.util.UUID;

public record MonitoredUrlResponse(
        UUID id,
        UUID competitorId,
        String url,
        String pageType,
        String scanFrequency,
        boolean isActive,
        String status,
        Instant lastCrawledAt,
        Instant nextScanAt,
        Instant createdAt
) {}
