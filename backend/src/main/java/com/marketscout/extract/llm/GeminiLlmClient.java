package com.marketscout.extract.llm;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

public class GeminiLlmClient implements LlmClient {

    private final RestClient restClient;
    private final String model;
    private final ObjectMapper objectMapper;

    public GeminiLlmClient(
        String baseUrl,
        String apiKey,
        String model,
        int timeoutSeconds
    ) {
        this.model = model;
        this.objectMapper = new ObjectMapper();

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(Math.min(timeoutSeconds, 15)));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));

        RestClient.Builder builder = RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(factory);

        if (apiKey != null && !apiKey.isBlank()) {
            builder.defaultHeader("x-goog-api-key", apiKey);
        }

        this.restClient = builder.build();
    }

    @Override
    public ExtractionResponse extract(ExtractionRequest request) {
        Map<String, Object> body = Map.of(
            "systemInstruction", Map.of(
                "parts", List.of(Map.of("text", request.systemPrompt()))
            ),
            "contents", List.of(
                Map.of(
                    "role", "user",
                    "parts", List.of(Map.of("text", request.userPrompt()))
                )
            ),
            "generationConfig", Map.of(
                "temperature", 0.0,
                "responseMimeType", "application/json",
                "maxOutputTokens", request.maxOutputTokens()
            )
        );

        String uri = "/v1beta/models/" + model + ":generateContent";
        String responseBody = restClient.post()
            .uri(uri)
            .body(body)
            .retrieve()
            .body(String.class);

        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String rawJson = root.path("candidates").get(0).path("content").path("parts").get(0).path("text").asString();
            JsonNode usage = root.path("usageMetadata");
            int promptTokens = usage.path("promptTokenCount").asInt(0);
            int completionTokens = usage.path("candidatesTokenCount").asInt(0);

            return new ExtractionResponse(rawJson, promptTokens, completionTokens, model);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse Gemini response: " + e.getMessage(), e);
        }
    }
}
