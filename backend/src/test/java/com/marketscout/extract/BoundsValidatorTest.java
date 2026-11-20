package com.marketscout.extract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BoundsValidatorTest {

    private BoundsValidator validator;

    @BeforeEach
    void setUp() {
        validator = new BoundsValidator();
    }

    @Test
    @DisplayName("Valid snapshot passes bounds validation")
    void validSnapshotPasses() {
        PlanTier tier = new PlanTier(
            "Pro",
            new BigDecimal("49.00"),
            new BigDecimal("39.00"),
            PricingModel.FLAT,
            "$49 / mo",
            List.of("10 Trackers", "Slack alerts")
        );
        PricingSnapshot snapshot = new PricingSnapshot("USD", "Save 20% annually", List.of(tier));

        assertDoesNotThrow(() -> validator.validate(snapshot));
    }

    @Test
    @DisplayName("Null snapshot or null tiers list is rejected")
    void nullSnapshotOrTiers() {
        assertThrows(ValidationBoundsException.class, () -> validator.validate(null));
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, null)));
    }

    @Test
    @DisplayName("Null tier or null tier features is rejected")
    void nullTierOrNullFeatures() {
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, java.util.Collections.singletonList(null))));

        PlanTier tierWithNullFeatures = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", null);
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tierWithNullFeatures))));

        PlanTier tierWithNullFeatureEntry = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", java.util.Collections.singletonList(null));
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tierWithNullFeatureEntry))));
    }

    @Test
    @DisplayName("Blank or null tier name is rejected")
    void blankOrNullTierName() {
        PlanTier nullName = new PlanTier(null, BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(nullName))));

        PlanTier blankName = new PlanTier("   ", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(blankName))));
    }

    @Test
    @DisplayName("Price below 0 or above 1,000,000 is rejected")
    void priceBoundsValidation() {
        PlanTier negativeMonthly = new PlanTier(
            "Pro", new BigDecimal("-1.00"), null, PricingModel.FLAT, "-$1", List.of()
        );
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(negativeMonthly))));

        PlanTier excessiveMonthly = new PlanTier(
            "Pro", new BigDecimal("1000000.01"), null, PricingModel.FLAT, "$1M+", List.of()
        );
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(excessiveMonthly))));

        PlanTier negativeAnnual = new PlanTier(
            "Pro", new BigDecimal("49.00"), new BigDecimal("-0.01"), PricingModel.FLAT, "$49", List.of()
        );
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(negativeAnnual))));
    }

    @Test
    @DisplayName("More than 12 tiers is rejected")
    void maxTiersValidation() {
        List<PlanTier> tiers = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            tiers.add(new PlanTier("Tier " + i, BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of()));
        }
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, tiers)));
    }

    @Test
    @DisplayName("More than 50 features per tier is rejected")
    void maxFeaturesValidation() {
        List<String> features = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            features.add("Feature " + i);
        }
        PlanTier tier = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", features);
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tier))));
    }

    @Test
    @DisplayName("String length bounds enforced (name <= 100, feature <= 150, billingNote <= 200, priceText <= 100)")
    void stringLengthBounds() {
        String longName = "A".repeat(101);
        PlanTier tierLongName = new PlanTier(longName, BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tierLongName))));

        String longFeature = "F".repeat(151);
        PlanTier tierLongFeature = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of(longFeature));
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tierLongFeature))));

        String longNote = "N".repeat(201);
        PlanTier validTier = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", longNote, List.of(validTier))));

        String longPriceText = "P".repeat(101);
        PlanTier tierLongPriceText = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, longPriceText, List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tierLongPriceText))));
    }

    @Test
    @DisplayName("Control characters or angle brackets in any string are strictly rejected")
    void controlCharactersAndAngleBracketsRejected() {
        // Angle brackets
        PlanTier htmlInName = new PlanTier("<script>alert(1)</script>", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(htmlInName))));

        PlanTier angleInFeature = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of("Feature <tag>"));
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(angleInFeature))));

        PlanTier angleInPriceText = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10 <br>", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(angleInPriceText))));

        // Control characters
        PlanTier nullByteInName = new PlanTier("Pro\u0000", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(nullByteInName))));

        PlanTier crlfInFeature = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of("Feature\r\nNewline"));
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(crlfInFeature))));
    }

    @Test
    @DisplayName("Currency must be valid ISO allowlist code or null")
    void currencyValidation() {
        PlanTier tier = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());

        // Allowed currencies
        assertDoesNotThrow(() -> validator.validate(new PricingSnapshot("USD", null, List.of(tier))));
        assertDoesNotThrow(() -> validator.validate(new PricingSnapshot("EUR", null, List.of(tier))));
        assertDoesNotThrow(() -> validator.validate(new PricingSnapshot("INR", null, List.of(tier))));
        assertDoesNotThrow(() -> validator.validate(new PricingSnapshot(null, null, List.of(tier))));

        // Invalid currencies
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("INVALID_CURRENCY", null, List.of(tier))));
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("US$", null, List.of(tier))));
    }

    @Test
    @DisplayName("PricingModel must not be null")
    void nullPricingModelRejected() {
        PlanTier tier = new PlanTier("Pro", BigDecimal.TEN, null, null, "$10", List.of());
        assertThrows(ValidationBoundsException.class, () -> validator.validate(new PricingSnapshot("USD", null, List.of(tier))));
    }
}
