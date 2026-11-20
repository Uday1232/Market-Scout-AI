package com.marketscout.extract;

import java.util.List;

public record PricingSnapshot(
    String currency,
    String billingNote,
    List<PlanTier> tiers
) {}
