package com.marketscout.dashboard.dto;

import java.util.List;

public record PriceTrendsResponse(
        String rank,
        int months,
        List<CompetitorTrendSeries> series
) {}
