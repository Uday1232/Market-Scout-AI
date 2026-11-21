package com.marketscout.change.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChangeEventSummaryResponse(
        UUID id,
        UUID monitoredUrlId,
        String url,
        String competitorName,
        String severity,
        String state,
        List<String> anomalyReasons,
        String summaryText,
        boolean isRead,
        Instant detectedAt,
        Instant confirmedAt
) {}
