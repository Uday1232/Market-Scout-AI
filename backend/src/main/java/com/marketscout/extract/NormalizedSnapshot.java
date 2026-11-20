package com.marketscout.extract;

import java.util.List;

public record NormalizedSnapshot(
    String currency,
    String billingNote,
    List<NormalizedTier> tiers
) {}
