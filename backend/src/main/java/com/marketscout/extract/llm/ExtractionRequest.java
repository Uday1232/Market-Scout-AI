package com.marketscout.extract.llm;

public record ExtractionRequest(
    String systemPrompt,
    String userPrompt,
    int maxOutputTokens
) {}
