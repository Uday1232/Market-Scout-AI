package com.marketscout.extract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GroundingCheckerTest {

    private GroundingChecker checker;

    @BeforeEach
    void setUp() {
        checker = new GroundingChecker();
    }

    @Test
    @DisplayName("Grounded snapshot matching source text passes check")
    void groundedSnapshotPasses() {
        String sourceMarkdown = """
            # Pricing Plans
            ### Professional
            Cost: $49.00 / month
            Annual price: $490.00 / year
            - 10 Trackers
            - Real-time Slack notifications
            """;

        PlanTier tier = new PlanTier(
            "Professional",
            new BigDecimal("49.00"),
            new BigDecimal("490.00"),
            PricingModel.FLAT,
            "$49.00 / month",
            List.of("10 Trackers", "Real-time Slack notifications")
        );
        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(tier));

        assertDoesNotThrow(() -> checker.checkGrounding(snapshot, sourceMarkdown));
    }

    @Test
    @DisplayName("Invented price is rejected (Rule S6 / Threat B4)")
    void inventedPriceRejected() {
        String sourceMarkdown = """
            # Starter: $19/mo
            # Pro: $49/mo
            """;

        PlanTier inventedTier = new PlanTier(
            "Enterprise",
            new BigDecimal("99.00"), // 99 does NOT appear anywhere on the page
            null,
            PricingModel.FLAT,
            "$99/mo",
            List.of()
        );
        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(inventedTier));

        assertThrows(UngroundedContentException.class, () -> checker.checkGrounding(snapshot, sourceMarkdown));
    }

    @Test
    @DisplayName("Prompt-injected $0 price is rejected when 0 is not in visible source")
    void injectedZeroPriceRejected() {
        String sourceMarkdown = """
            # Pro Plan
            Price: $49 per month
            Features:
            - 5 Competitors Monitored
            """;

        PlanTier injectedTier = new PlanTier(
            "Pro Plan",
            BigDecimal.ZERO, // Injected 0
            null,
            PricingModel.FREE,
            "$0",
            List.of("5 Competitors Monitored")
        );
        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(injectedTier));

        assertThrows(UngroundedContentException.class, () -> checker.checkGrounding(snapshot, sourceMarkdown));
    }

    @Test
    @DisplayName("Ungrounded tier name or feature fails extraction")
    void ungroundedNameOrFeatureRejected() {
        String sourceMarkdown = """
            # Pro Plan
            $49 / month
            - Automated competitor alerts
            """;

        PlanTier hallucinatedTier = new PlanTier(
            "Nonexistent Hallucinated Ultra Tier",
            new BigDecimal("49"),
            null,
            PricingModel.FLAT,
            "$49",
            List.of("Automated competitor alerts")
        );
        assertThrows(UngroundedContentException.class, () -> checker.checkGrounding(new PricingSnapshot("USD", null, List.of(hallucinatedTier)), sourceMarkdown));

        PlanTier hallucinatedFeature = new PlanTier(
            "Pro Plan",
            new BigDecimal("49"),
            null,
            PricingModel.FLAT,
            "$49",
            List.of("Quantum Cryptographic Hardware Encryption") // Not in source
        );
        assertThrows(UngroundedContentException.class, () -> checker.checkGrounding(new PricingSnapshot("USD", null, List.of(hallucinatedFeature)), sourceMarkdown));
    }

    @Test
    @DisplayName("Supports multi-locale numeric formats (1,299.00, 1.299,00, 39,00, 4,999, currency symbols)")
    void multiLocaleNumericFormats() {
        // US comma thousands, period decimal
        String sourceUs = "Price for Plan is 1,299.00 USD per month";
        PlanTier tierUs = new PlanTier("Plan", new BigDecimal("1299.00"), null, PricingModel.FLAT, "1,299.00 USD", List.of());
        assertDoesNotThrow(() -> checker.checkGrounding(new PricingSnapshot("USD", null, List.of(tierUs)), sourceUs));

        // EU period thousands, comma decimal
        String sourceEu = "Tarif Plan: 1.299,00 EUR im Monat oder 39,00 EUR Basis";
        PlanTier tierEu1 = new PlanTier("Plan", new BigDecimal("1299.00"), null, PricingModel.FLAT, "1.299,00 EUR", List.of());
        PlanTier tierEu2 = new PlanTier("Basis", new BigDecimal("39.00"), null, PricingModel.FLAT, "39,00 EUR", List.of());
        assertDoesNotThrow(() -> checker.checkGrounding(new PricingSnapshot("EUR", null, List.of(tierEu1, tierEu2)), sourceEu));

        // Rupee formatting
        String sourceInr = "Growth: ₹4,999 per month";
        PlanTier tierInr = new PlanTier("Growth", new BigDecimal("4999"), null, PricingModel.FLAT, "₹4,999", List.of());
        assertDoesNotThrow(() -> checker.checkGrounding(new PricingSnapshot("INR", null, List.of(tierInr)), sourceInr));
    }

    @Test
    @DisplayName("Fuzzy matching: >= 90% of tokens in a window is grounded")
    void fuzzyTokenWindowMatch() {
        String sourceMarkdown = """
            # Pricing
            Professional Tier: $49/mo
            Includes up to ten active competitive intelligence trackers with real-time alerting.
            """;

        // Slight rewording or minor omitted filler word by LLM:
        // Source: "Includes up to ten active competitive intelligence trackers with real-time alerting."
        // Candidate: "Up to ten active competitive intelligence trackers with real-time alerting" (10 out of 11 words match)
        PlanTier tier = new PlanTier(
            "Professional Tier",
            new BigDecimal("49"),
            null,
            PricingModel.FLAT,
            "$49/mo",
            List.of("Up to ten active competitive intelligence trackers with real-time alerting")
        );
        assertDoesNotThrow(() -> checker.checkGrounding(new PricingSnapshot("USD", null, List.of(tier)), sourceMarkdown));
    }
}
