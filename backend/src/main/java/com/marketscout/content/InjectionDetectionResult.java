package com.marketscout.content;

public record InjectionDetectionResult(
    boolean detected,
    InjectionCategory category
) {}
