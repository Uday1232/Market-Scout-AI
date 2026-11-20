package com.marketscout.diff;

import java.util.List;

public record DiffResult(
    PricingDiff diff,
    Severity severity,
    List<AnomalyCode> anomalies,
    String summary,
    boolean isEmpty
) {}
