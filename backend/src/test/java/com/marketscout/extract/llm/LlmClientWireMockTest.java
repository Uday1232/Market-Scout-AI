package com.marketscout.extract.llm;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

class LlmClientWireMockTest {

    private static WireMockServer wireMockServer;

    @BeforeAll
    static void startWireMock() {
        wireMockServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        wireMockServer.start();
        WireMock.configureFor("localhost", wireMockServer.port());
    }

    @AfterAll
    static void stopWireMock() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @BeforeEach
    void resetWireMock() {
        wireMockServer.resetAll();
    }

    @Test
    @DisplayName("GeminiLlmClient sends contract-compliant request (temp 0, json output, no tools) and parses response")
    void geminiLlmClientContract() {
        String apiKey = "secret-gemini-api-key";
        String model = "gemini-1.5-flash";
        String baseUrl = wireMockServer.baseUrl();

        String geminiResponse = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "text": "{\\"currency\\":\\"USD\\",\\"tiers\\":[]}"
                      }
                    ],
                    "role": "model"
                  },
                  "finishReason": "STOP"
                }
              ],
              "usageMetadata": {
                "promptTokenCount": 120,
                "candidatesTokenCount": 45,
                "totalTokenCount": 165
              }
            }
            """;

        stubFor(post(urlPathEqualTo("/v1beta/models/" + model + ":generateContent"))
            .withHeader("x-goog-api-key", equalTo(apiKey))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(geminiResponse)));

        GeminiLlmClient client = new GeminiLlmClient(baseUrl, apiKey, model, 60);
        ExtractionRequest request = new ExtractionRequest("Extract pricing", "<untrusted>Data</untrusted>", 2048);

        ExtractionResponse response = client.extract(request);

        assertNotNull(response);
        assertEquals("{\"currency\":\"USD\",\"tiers\":[]}", response.rawJson());
        assertEquals(120, response.promptTokens());
        assertEquals(45, response.completionTokens());
        assertEquals(model, response.modelName());

        // Verify request payload shape: temperature 0, responseMimeType json, no tools
        verify(postRequestedFor(urlPathEqualTo("/v1beta/models/" + model + ":generateContent"))
            .withRequestBody(matchingJsonPath("$.generationConfig[?(@.temperature == 0.0)]"))
            .withRequestBody(matchingJsonPath("$.generationConfig[?(@.responseMimeType == 'application/json')]"))
            .withRequestBody(matchingJsonPath("$.systemInstruction.parts[?(@.text == 'Extract pricing')]"))
            .withRequestBody(matchingJsonPath("$.contents[0].parts[?(@.text == '<untrusted>Data</untrusted>')]"))
            .withRequestBody(matchingJsonPath("$[?(!@.tools)]")));
    }

    @Test
    @DisplayName("OllamaLlmClient sends contract-compliant request (num_ctx >= 12288, temp 0, format json) and parses response")
    void ollamaLlmClientContract() {
        String model = "llama3.2";
        String baseUrl = wireMockServer.baseUrl();

        String ollamaResponse = """
            {
              "model": "llama3.2",
              "created_at": "2026-11-20T22:00:00Z",
              "message": {
                "role": "assistant",
                "content": "{\\"currency\\":\\"EUR\\",\\"tiers\\":[]}"
              },
              "done": true,
              "prompt_eval_count": 210,
              "eval_count": 80
            }
            """;

        stubFor(post(urlPathEqualTo("/api/chat"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(ollamaResponse)));

        OllamaLlmClient client = new OllamaLlmClient(baseUrl, model, 60);
        ExtractionRequest request = new ExtractionRequest("Extract pricing", "<untrusted>Data</untrusted>", 2048);

        ExtractionResponse response = client.extract(request);

        assertNotNull(response);
        assertEquals("{\"currency\":\"EUR\",\"tiers\":[]}", response.rawJson());
        assertEquals(210, response.promptTokens());
        assertEquals(80, response.completionTokens());
        assertEquals(model, response.modelName());

        // Verify request payload shape: temperature 0, num_ctx >= 12288, format json, no tools
        verify(postRequestedFor(urlPathEqualTo("/api/chat"))
            .withRequestBody(matchingJsonPath("$.options[?(@.temperature == 0.0)]"))
            .withRequestBody(matchingJsonPath("$.options[?(@.num_ctx >= 12288)]"))
            .withRequestBody(matchingJsonPath("$[?(@.format == 'json')]"))
            .withRequestBody(matchingJsonPath("$.messages[?(@.role == 'system' && @.content == 'Extract pricing')]"))
            .withRequestBody(matchingJsonPath("$.messages[?(@.role == 'user' && @.content == '<untrusted>Data</untrusted>')]"))
            .withRequestBody(matchingJsonPath("$[?(!@.tools)]")));
    }
}
