package com.marketscout.dashboard.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PriceTrendPoint(
        Instant timestamp,
        BigDecimal price,
        String tierName
) {}
