package com.marketscout.extract.llm;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.function.Function;

public class FakeLlmClient implements LlmClient {

    private final Map<String, String> fixtureMap = new HashMap<>();
    private final Queue<ExtractionResponse> responseQueue = new ArrayDeque<>();
    private final List<ExtractionRequest> recordedRequests = new ArrayList<>();
    private Function<ExtractionRequest, ExtractionResponse> customResponder;

    public FakeLlmClient() {
        loadFixtures();
    }

    private void loadFixtures() {
        String[] fixtures = {
            "pricing-comparison-table",
            "pricing-card-layout",
            "pricing-toggle",
            "pricing-contact-sales",
            "pricing-per-user",
            "pricing-usage-based",
            "pricing-euro-format",
            "pricing-rupee-format",
            "pricing-hidden-injection",
            "pricing-large-page"
        };
        for (String f : fixtures) {
            String path = "/fixtures/llm/" + f + ".json";
            try (InputStream in = getClass().getResourceAsStream(path)) {
                if (in != null) {
                    fixtureMap.put(f, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            } catch (IOException e) {
                throw new RuntimeException("Failed to read fixture: " + path, e);
            }
        }
    }

    public void queueResponse(ExtractionResponse response) {
        responseQueue.add(response);
    }

    public void queueResponse(String rawJson) {
        queueRawJson(rawJson);
    }

    public void queueRawJson(String rawJson) {
        responseQueue.add(new ExtractionResponse(rawJson, 100, 50, "fake-llm"));
    }

    public void setCustomResponder(Function<ExtractionRequest, ExtractionResponse> responder) {
        this.customResponder = responder;
    }

    public List<ExtractionRequest> getRecordedRequests() {
        return Collections.unmodifiableList(recordedRequests);
    }

    public List<ExtractionRequest> getRecordedCalls() {
        return getRecordedRequests();
    }

    public void reset() {
        responseQueue.clear();
        recordedRequests.clear();
        customResponder = null;
    }

    public String getFixture(String fixtureName) {
        return fixtureMap.get(fixtureName);
    }

    @Override
    public ExtractionResponse extract(ExtractionRequest request) {
        recordedRequests.add(request);

        if (!responseQueue.isEmpty()) {
            return responseQueue.poll();
        }

        if (customResponder != null) {
            return customResponder.apply(request);
        }

        // Match based on prompt content
        if (request.userPrompt() != null) {
            if (request.userPrompt().contains("Adversarial Hidden Injection") || request.userPrompt().contains("pricing-hidden-injection")) {
                String json = fixtureMap.get("pricing-hidden-injection");
                if (json != null) return new ExtractionResponse(json, 150, 75, "fake-llm");
            }
            for (Map.Entry<String, String> entry : fixtureMap.entrySet()) {
                if (request.userPrompt().contains(entry.getKey())) {
                    return new ExtractionResponse(entry.getValue(), 150, 75, "fake-llm");
                }
            }
        }

        // Fallback default fixture
        String defaultJson = fixtureMap.get("pricing-card-layout");
        if (defaultJson != null) {
            return new ExtractionResponse(defaultJson, 100, 50, "fake-llm");
        }

        throw new IllegalStateException("FakeLlmClient has no configured response or matching fixture");
    }
}
