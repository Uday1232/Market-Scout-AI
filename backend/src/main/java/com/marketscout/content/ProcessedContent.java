package com.marketscout.content;

public record ProcessedContent(
    String markdown,
    String hash,
    boolean truncated,
    boolean injectionSuspected
) {}
