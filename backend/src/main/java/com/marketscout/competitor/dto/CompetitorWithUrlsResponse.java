package com.marketscout.competitor.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CompetitorWithUrlsResponse(
        UUID id,
        String name,
        String domain,
        Instant createdAt,
        List<MonitoredUrlSummaryResponse> urls
) {}
