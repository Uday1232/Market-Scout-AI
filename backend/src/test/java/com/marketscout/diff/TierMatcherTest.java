package com.marketscout.diff;

import com.marketscout.extract.PlanTier;
import com.marketscout.extract.PricingModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TierMatcherTest {

    private TierMatcher tierMatcher;

    @BeforeEach
    void setUp() {
        tierMatcher = new TierMatcher();
    }

    @Test
    @DisplayName("Tiers matching by tier_key match directly")
    void matchByTierKey() {
        PlanTier oldPro = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of("Feature 1"));
        PlanTier newPro = new PlanTier("Pro", new BigDecimal("39.00"), null, PricingModel.FLAT, "$39", List.of("Feature 1"));

        TierMatcher.MatchResult result = tierMatcher.match(List.of(oldPro), List.of(newPro));
        assertEquals(1, result.matchedPairs().size());
        assertTrue(result.matchedPairs().containsKey(oldPro));
        assertEquals(newPro, result.matchedPairs().get(oldPro));
        assertTrue(result.addedTiers().isEmpty());
        assertTrue(result.removedTiers().isEmpty());
        assertTrue(result.renamedTiers().isEmpty());
    }

    @Test
    @DisplayName("Tier rename detected when Jaccard feature overlap >= 0.60")
    void renameDetectedByFeatureOverlap() {
        // "Pro Plan" vs "Professional": tier keys differ ("pro-plan" vs "professional")
        // Features: 4 out of 5 shared -> Jaccard = 4 / 6 = 0.667 >= 0.60
        PlanTier oldTier = new PlanTier("Pro Plan", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49",
            List.of("10 Trackers", "Slack alerts", "CSV Export", "API Access", "Phone support"));
        PlanTier newTier = new PlanTier("Professional", new BigDecimal("59.00"), null, PricingModel.FLAT, "$59",
            List.of("10 Trackers", "Slack alerts", "CSV Export", "API Access", "Webhook integration"));

        TierMatcher.MatchResult result = tierMatcher.match(List.of(oldTier), List.of(newTier));
        assertEquals(1, result.renamedTiers().size());
        TierRename rename = result.renamedTiers().get(0);
        assertEquals("pro-plan", rename.oldTierKey());
        assertEquals("professional", rename.newTierKey());
        assertTrue(result.matchedPairs().containsKey(oldTier));
        assertTrue(result.addedTiers().isEmpty());
        assertTrue(result.removedTiers().isEmpty());
    }

    @Test
    @DisplayName("Tier rename detected when monthly price is equal and Jaccard overlap >= 0.40")
    void renameDetectedByEqualPriceAndModerateOverlap() {
        // Equal price $49. 2 out of 4 shared features -> Jaccard = 2 / 4 = 0.50 >= 0.40
        PlanTier oldTier = new PlanTier("Standard", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49",
            List.of("Feature A", "Feature B", "Old Exclusive"));
        PlanTier newTier = new PlanTier("Growth", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49",
            List.of("Feature A", "Feature B", "New Exclusive"));

        TierMatcher.MatchResult result = tierMatcher.match(List.of(oldTier), List.of(newTier));
        assertEquals(1, result.renamedTiers().size());
        assertEquals("standard", result.renamedTiers().get(0).oldTierKey());
        assertEquals("growth", result.renamedTiers().get(0).newTierKey());
    }

    @Test
    @DisplayName("Unmatched tiers with low overlap are classified as removed and added")
    void unmatchedClassifiedAsRemovedAndAdded() {
        PlanTier oldTier = new PlanTier("Legacy Tier", new BigDecimal("10.00"), null, PricingModel.FLAT, "$10",
            List.of("Legacy Feature 1", "Legacy Feature 2"));
        PlanTier newTier = new PlanTier("AI Supreme", new BigDecimal("99.00"), null, PricingModel.FLAT, "$99",
            List.of("AI Model 1", "AI Model 2"));

        TierMatcher.MatchResult result = tierMatcher.match(List.of(oldTier), List.of(newTier));
        assertEquals(0, result.renamedTiers().size());
        assertEquals(1, result.removedTiers().size());
        assertEquals("legacy-tier", result.removedTiers().get(0).tierKey());
        assertEquals(1, result.addedTiers().size());
        assertEquals("ai-supreme", result.addedTiers().get(0).tierKey());
    }
}
