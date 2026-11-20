package com.marketscout.diff;

import com.marketscout.extract.PricingModel;

public record PricingModelChange(
    String tierKey,
    String tierName,
    PricingModel oldModel,
    PricingModel newModel
) {}
