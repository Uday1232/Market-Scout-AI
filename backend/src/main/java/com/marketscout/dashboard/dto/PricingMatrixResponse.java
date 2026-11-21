package com.marketscout.dashboard.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PricingMatrixResponse(
        List<CompetitorPricingMatrix> competitors
) {}
