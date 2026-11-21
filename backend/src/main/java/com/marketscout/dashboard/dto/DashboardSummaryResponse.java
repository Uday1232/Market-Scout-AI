package com.marketscout.dashboard.dto;

public record DashboardSummaryResponse(
        long monitoredUrls,
        long competitors,
        long confirmedHighChanges30d,
        long itemsNeedingReview,
        long crawlsThisMonth,
        long unchangedCrawls
) {}
