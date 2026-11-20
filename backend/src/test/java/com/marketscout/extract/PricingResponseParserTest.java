package com.marketscout.extract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PricingResponseParserTest {

    private PricingResponseParser parser;

    @BeforeEach
    void setUp() {
        parser = new PricingResponseParser();
    }

    @Test
    @DisplayName("Valid JSON strictly parses into PricingSnapshot and PlanTier records")
    void parsesValidJson() {
        String validJson = """
            {
              "currency": "USD",
              "billingNote": "Billed annually",
              "tiers": [
                {
                  "name": "Starter",
                  "monthlyPrice": 19.0,
                  "annualMonthlyPrice": 15.0,
                  "pricingModel": "FLAT",
                  "priceText": "$19 / month",
                  "features": ["Feature A", "Feature B"]
                }
              ]
            }
            """;

        PricingSnapshot snapshot = parser.parse(validJson);
        assertNotNull(snapshot);
        assertEquals("USD", snapshot.currency());
        assertEquals("Billed annually", snapshot.billingNote());
        assertEquals(1, snapshot.tiers().size());

        PlanTier tier = snapshot.tiers().getFirst();
        assertEquals("Starter", tier.name());
        assertEquals(new BigDecimal("19.0"), tier.monthlyPrice());
        assertEquals(new BigDecimal("15.0"), tier.annualMonthlyPrice());
        assertEquals(PricingModel.FLAT, tier.pricingModel());
        assertEquals("$19 / month", tier.priceText());
        assertEquals(2, tier.features().size());
        assertEquals("Feature A", tier.features().get(0));
    }

    @Test
    @DisplayName("Rejects unknown properties (Rule S6 / Threat B5)")
    void rejectsUnknownProperties() {
        String jsonWithExtraField = """
            {
              "currency": "USD",
              "extra_field": "injected_property",
              "tiers": []
            }
            """;

        assertThrows(Exception.class, () -> parser.parse(jsonWithExtraField));
    }

    @Test
    @DisplayName("Rejects wrong types in fields")
    void rejectsWrongTypes() {
        String jsonWithArrayForString = """
            {
              "currency": ["USD"],
              "tiers": []
            }
            """;
        assertThrows(Exception.class, () -> parser.parse(jsonWithArrayForString));

        String jsonWithStringForArray = """
            {
              "currency": "USD",
              "tiers": "not-an-array"
            }
            """;
        assertThrows(Exception.class, () -> parser.parse(jsonWithStringForArray));
    }

    @Test
    @DisplayName("Rejects missing arrays or null tiers/features")
    void rejectsMissingArrays() {
        String missingTiers = """
            {
              "currency": "USD",
              "billingNote": null
            }
            """;
        assertThrows(Exception.class, () -> parser.parse(missingTiers));

        String nullFeatures = """
            {
              "currency": "USD",
              "billingNote": null,
              "tiers": [
                {
                  "name": "Pro",
                  "monthlyPrice": 49.0,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FLAT",
                  "priceText": "$49",
                  "features": null
                }
              ]
            }
            """;
        assertThrows(Exception.class, () -> parser.parse(nullFeatures));
    }

    @Test
    @DisplayName("Rejects extra text or markdown wrapping around JSON")
    void rejectsExtraTextAroundJson() {
        String markdownWrapped = """
            ```json
            {
              "currency": "USD",
              "tiers": []
            }
            ```
            """;
        assertThrows(Exception.class, () -> parser.parse(markdownWrapped));

        String conversationalPreamble = """
            Here is the extracted pricing JSON:
            {
              "currency": "USD",
              "tiers": []
            }
            """;
        assertThrows(Exception.class, () -> parser.parse(conversationalPreamble));
    }
}
