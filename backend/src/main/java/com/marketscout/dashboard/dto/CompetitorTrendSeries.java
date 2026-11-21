package com.marketscout.dashboard.dto;

import java.util.List;
import java.util.UUID;

public record CompetitorTrendSeries(
        UUID competitorId,
        String competitorName,
        String currency,
        List<PriceTrendPoint> points
) {}
