package com.marketscout.content;

public record TruncationResult(
    String content,
    boolean truncated
) {}
