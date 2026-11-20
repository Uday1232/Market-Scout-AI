package com.marketscout.extract;

public record ExtractionOutcome(
    PricingSnapshot snapshot,
    NormalizedSnapshot normalizedSnapshot,
    ConsensusStatus consensusStatus,
    int promptTokens,
    int completionTokens,
    int llmCalls
) {}
