package com.marketscout.extract;

import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@Component
public class PricingResponseParser {

    private final ObjectMapper objectMapper;

    public PricingResponseParser() {
        this.objectMapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    }

    public PricingSnapshot parse(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("Raw JSON must not be null or blank");
        }

        String trimmed = rawJson.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new IllegalArgumentException("Extracted response must be a single raw JSON object without external formatting or prose");
        }

        try (JsonParser parser = objectMapper.createParser(trimmed)) {
            // Root token must be start of object
            JsonToken first = parser.nextToken();
            if (first != JsonToken.START_OBJECT) {
                throw new IllegalArgumentException("Expected JSON object but was " + first);
            }

            PricingSnapshot snapshot = objectMapper.readValue(parser, PricingSnapshot.class);

            if (parser.nextToken() != null) {
                throw new IllegalArgumentException("Unexpected content following root JSON object");
            }

            if (snapshot.tiers() == null) {
                throw new IllegalArgumentException("Snapshot tiers array must not be null");
            }

            for (PlanTier tier : snapshot.tiers()) {
                if (tier.features() == null) {
                    throw new IllegalArgumentException("Tier features array must not be null for tier: " + tier.name());
                }
            }

            return snapshot;
        } catch (Exception e) {
            throw new IllegalArgumentException("Failed to strictly parse pricing JSON: " + e.getMessage(), e);
        }
    }
}
