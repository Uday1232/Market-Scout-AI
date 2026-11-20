package com.marketscout.extract.llm;

public record ExtractionResponse(
    String rawJson,
    int promptTokens,
    int completionTokens,
    String modelName
) {}
