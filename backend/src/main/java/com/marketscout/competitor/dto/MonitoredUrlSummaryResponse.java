package com.marketscout.competitor.dto;

import java.time.Instant;
import java.util.UUID;

public record MonitoredUrlSummaryResponse(
        UUID id,
        String url,
        String scanFrequency,
        boolean isActive,
        String status,
        Instant lastCrawledAt,
        Instant nextScanAt
) {}
