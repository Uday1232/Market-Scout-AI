package com.marketscout.dashboard.dto;

import java.util.List;
import java.util.UUID;

public record CompetitorPricingMatrix(
        UUID competitorId,
        String competitorName,
        String domain,
        UUID urlId,
        String url,
        List<PricingTierMatrixItem> tiers,
        LatestChangeSummary latestChange
) {}
