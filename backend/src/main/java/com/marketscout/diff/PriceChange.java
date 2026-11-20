package com.marketscout.diff;

import java.math.BigDecimal;

public record PriceChange(
    String tierKey,
    String tierName,
    PriceField field,
    BigDecimal oldValue,
    BigDecimal newValue,
    BigDecimal deltaAmount,
    BigDecimal deltaPercent
) {}
