package com.marketscout.extract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TierNormalizerTest {

    private TierNormalizer normalizer;

    @BeforeEach
    void setUp() {
        normalizer = new TierNormalizer();
    }

    @Test
    @DisplayName("Null snapshot returns null")
    void nullSnapshotReturnsNull() {
        assertNull(normalizer.normalize(null));
    }

    @Test
    @DisplayName("Tier with null name or null features normalizes cleanly")
    void tierWithNullNameOrNullFeatures() {
        PlanTier tier = new PlanTier(null, BigDecimal.TEN, null, PricingModel.FLAT, "$10", null);
        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(tier));

        NormalizedSnapshot normalized = normalizer.normalize(snapshot);
        assertNotNull(normalized);
        assertEquals(1, normalized.tiers().size());
        assertEquals("", normalized.tiers().get(0).tierKey());
        assertTrue(normalized.tiers().get(0).normalizedFeatures().isEmpty());
    }

    @Test
    @DisplayName("Normalizes tier keys and computes tier rank ascending for positive monthly prices")
    void normalizesTiersAndRanks() {
        PlanTier freeTier = new PlanTier(
            "Free Starter",
            BigDecimal.ZERO,
            null,
            PricingModel.FREE,
            "$0",
            List.of("Basic scan", "Basic scan") // duplicate
        );
        PlanTier proTier = new PlanTier(
            "Professional Plus",
            new BigDecimal("49.00"),
            new BigDecimal("39.00"),
            PricingModel.FLAT,
            "$49",
            List.of("10 Trackers", "Slack Alerts")
        );
        PlanTier teamTier = new PlanTier(
            "Team Enterprise",
            new BigDecimal("99.00"),
            null,
            PricingModel.FLAT,
            "$99",
            List.of("Unlimited Trackers")
        );
        PlanTier customTier = new PlanTier(
            "Custom Corporate",
            null,
            null,
            PricingModel.CUSTOM,
            "Contact sales",
            List.of("Dedicated SLA")
        );

        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(teamTier, freeTier, proTier, customTier));
        NormalizedSnapshot normalized = normalizer.normalize(snapshot);

        assertNotNull(normalized);
        assertEquals(4, normalized.tiers().size());

        // Free tier: unranked
        NormalizedTier normFree = normalized.tiers().stream().filter(t -> t.tierKey().contains("free")).findFirst().orElseThrow();
        assertNull(normFree.tierRank(), "Free tier must have null tierRank");
        assertEquals(1, normFree.normalizedFeatures().size(), "Duplicate features must be deduplicated");

        // Custom tier: unranked
        NormalizedTier normCustom = normalized.tiers().stream().filter(t -> t.tierKey().contains("custom")).findFirst().orElseThrow();
        assertNull(normCustom.tierRank(), "Custom tier must have null tierRank");

        // Pro tier ($49): cheapest paid tier -> rank 1
        NormalizedTier normPro = normalized.tiers().stream().filter(t -> t.tierKey().contains("pro")).findFirst().orElseThrow();
        assertEquals(1, normPro.tierRank());

        // Team tier ($99): second paid tier -> rank 2
        NormalizedTier normTeam = normalized.tiers().stream().filter(t -> t.tierKey().contains("team")).findFirst().orElseThrow();
        assertEquals(2, normTeam.tierRank());
    }
}
