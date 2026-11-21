package com.marketscout.dashboard.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record PricingTierMatrixItem(
        UUID id,
        String tierKey,
        String tierName,
        short tierRank,
        BigDecimal monthlyPrice,
        BigDecimal annualMonthlyPrice,
        String currency,
        String pricingModel,
        String priceText
) {}
