package com.marketscout.extract.llm;

public interface LlmClient {
    ExtractionResponse extract(ExtractionRequest request);
}
