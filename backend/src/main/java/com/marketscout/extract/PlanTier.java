package com.marketscout.extract;

import java.math.BigDecimal;
import java.util.List;

public record PlanTier(
    String name,
    BigDecimal monthlyPrice,
    BigDecimal annualMonthlyPrice,
    PricingModel pricingModel,
    String priceText,
    List<String> features
) {}
