package com.marketscout.dashboard.dto;

import java.time.Instant;
import java.util.UUID;

public record LatestChangeSummary(
        UUID changeEventId,
        String severity,
        String summaryText,
        Instant detectedAt
) {}
