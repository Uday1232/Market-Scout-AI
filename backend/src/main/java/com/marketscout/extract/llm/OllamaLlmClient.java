package com.marketscout.extract.llm;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

public class OllamaLlmClient implements LlmClient {

    private final RestClient restClient;
    private final String model;
    private final ObjectMapper objectMapper;

    public OllamaLlmClient(
        String baseUrl,
        String model,
        int timeoutSeconds
    ) {
        this.model = model;
        this.objectMapper = new ObjectMapper();

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(Math.min(timeoutSeconds, 15)));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));

        this.restClient = RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(factory)
            .build();
    }

    @Override
    public ExtractionResponse extract(ExtractionRequest request) {
        Map<String, Object> body = Map.of(
            "model", model,
            "messages", List.of(
                Map.of("role", "system", "content", request.systemPrompt()),
                Map.of("role", "user", "content", request.userPrompt())
            ),
            "stream", false,
            "format", "json",
            "options", Map.of(
                "temperature", 0.0,
                "num_ctx", 12288,
                "num_predict", request.maxOutputTokens()
            )
        );

        String responseBody = restClient.post()
            .uri("/api/chat")
            .body(body)
            .retrieve()
            .body(String.class);

        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String rawJson = root.path("message").path("content").asString();
            int promptTokens = root.path("prompt_eval_count").asInt(0);
            int completionTokens = root.path("eval_count").asInt(0);

            return new ExtractionResponse(rawJson, promptTokens, completionTokens, model);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Ollama response: " + e.getMessage(), e);
        }
    }
}
