package com.marketscout.extract;

import java.util.Set;

public record NormalizedTier(
    String tierKey,
    Integer tierRank,
    PlanTier rawTier,
    Set<String> normalizedFeatures
) {}
