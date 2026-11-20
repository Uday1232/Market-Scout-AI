package com.marketscout.extract.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class LlmConfig {

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.llm.provider", havingValue = "gemini")
    public LlmClient geminiLlmClient(
        @Value("${app.llm.gemini.base-url:https://generativelanguage.googleapis.com}") String baseUrl,
        @Value("${app.llm.gemini.api-key:}") String apiKey,
        @Value("${app.llm.gemini.model:gemini-1.5-flash}") String model,
        @Value("${app.extraction.timeout-seconds:60}") int timeoutSeconds
    ) {
        return new GeminiLlmClient(baseUrl, apiKey, model, timeoutSeconds);
    }

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.llm.provider", havingValue = "ollama", matchIfMissing = true)
    public LlmClient ollamaLlmClient(
        @Value("${app.llm.ollama.base-url:http://localhost:11434}") String baseUrl,
        @Value("${app.llm.ollama.model:llama3.2}") String model,
        @Value("${app.extraction.timeout-seconds:60}") int timeoutSeconds
    ) {
        return new OllamaLlmClient(baseUrl, model, timeoutSeconds);
    }
}
