package com.marketscout.change.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChangeEventDetailResponse(
        UUID id,
        UUID monitoredUrlId,
        String url,
        String competitorName,
        UUID previousSnapshotId,
        Instant previousSnapshotCrawledAt,
        UUID currentSnapshotId,
        Instant currentSnapshotCrawledAt,
        String severity,
        String state,
        List<String> anomalyReasons,
        String summaryText,
        Object diffPayload,
        boolean isRead,
        Instant detectedAt,
        Instant confirmedAt,
        UUID reviewedBy,
        Instant reviewedAt
) {}
