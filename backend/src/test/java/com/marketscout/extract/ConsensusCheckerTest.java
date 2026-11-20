package com.marketscout.extract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ConsensusCheckerTest {

    private ConsensusChecker consensusChecker;

    @BeforeEach
    void setUp() {
        consensusChecker = new ConsensusChecker();
    }

    @Test
    @DisplayName("Identical normalized snapshots agree")
    void identicalSnapshotsAgree() {
        PlanTier tier = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of("10 Trackers"));
        NormalizedTier normTier = new NormalizedTier("pro", 1, tier, Set.of("10 trackers"));
        NormalizedSnapshot snap1 = new NormalizedSnapshot("USD", "Note", List.of(normTier));
        NormalizedSnapshot snap2 = new NormalizedSnapshot("USD", "Note", List.of(normTier));

        assertTrue(consensusChecker.agree(snap1, snap2));
    }

    @Test
    @DisplayName("Snapshots with reordered features still agree")
    void reorderedFeaturesAgree() {
        PlanTier tier1 = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of("10 Trackers", "Slack"));
        PlanTier tier2 = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of("Slack", "10 Trackers"));

        NormalizedTier normTier1 = new NormalizedTier("pro", 1, tier1, Set.of("10 trackers", "slack"));
        NormalizedTier normTier2 = new NormalizedTier("pro", 1, tier2, Set.of("slack", "10 trackers"));

        NormalizedSnapshot snap1 = new NormalizedSnapshot("USD", null, List.of(normTier1));
        NormalizedSnapshot snap2 = new NormalizedSnapshot("USD", null, List.of(normTier2));

        assertTrue(consensusChecker.agree(snap1, snap2));
    }

    @Test
    @DisplayName("Null snapshots or null comparisons return false or true appropriately")
    void nullSnapshotsOrTiers() {
        NormalizedSnapshot snap = new NormalizedSnapshot("USD", null, List.of());
        assertFalse(consensusChecker.agree(null, snap));
        assertFalse(consensusChecker.agree(snap, null));

        NormalizedSnapshot nullTiers1 = new NormalizedSnapshot("USD", null, null);
        NormalizedSnapshot nullTiers2 = new NormalizedSnapshot("USD", null, null);
        assertTrue(consensusChecker.agree(nullTiers1, nullTiers2));
        assertFalse(consensusChecker.agree(nullTiers1, snap));
    }

    @Test
    @DisplayName("Currency mismatch returns false")
    void currencyMismatch() {
        NormalizedSnapshot usd = new NormalizedSnapshot("USD", null, List.of());
        NormalizedSnapshot eur = new NormalizedSnapshot("EUR", null, List.of());
        assertFalse(consensusChecker.agree(usd, eur));
    }

    @Test
    @DisplayName("Tier size or tier key mismatch returns false")
    void tierSizeOrKeyMismatch() {
        PlanTier pro = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());
        PlanTier enterprise = new PlanTier("Enterprise", new BigDecimal("99.00"), null, PricingModel.FLAT, "$99", List.of());

        NormalizedTier normPro = new NormalizedTier("pro", 1, pro, Set.of());
        NormalizedTier normEnterprise = new NormalizedTier("enterprise", 2, enterprise, Set.of());

        NormalizedSnapshot snap1 = new NormalizedSnapshot("USD", null, List.of(normPro));
        NormalizedSnapshot snap2 = new NormalizedSnapshot("USD", null, List.of(normPro, normEnterprise));
        NormalizedSnapshot snap3 = new NormalizedSnapshot("USD", null, List.of(normEnterprise));

        assertFalse(consensusChecker.agree(snap1, snap2));
        assertFalse(consensusChecker.agree(snap1, snap3));
    }

    @Test
    @DisplayName("Pricing model or annual price or feature mismatch returns false")
    void fieldMismatches() {
        PlanTier flat = new PlanTier("Pro", new BigDecimal("49.00"), new BigDecimal("39.00"), PricingModel.FLAT, "$49", List.of());
        PlanTier perUser = new PlanTier("Pro", new BigDecimal("49.00"), new BigDecimal("39.00"), PricingModel.PER_USER, "$49", List.of());
        PlanTier diffAnnual = new PlanTier("Pro", new BigDecimal("49.00"), new BigDecimal("35.00"), PricingModel.FLAT, "$49", List.of());
        PlanTier nullAnnual = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());

        NormalizedSnapshot snapFlat = new NormalizedSnapshot("USD", null, List.of(new NormalizedTier("pro", 1, flat, Set.of("f1"))));
        NormalizedSnapshot snapPerUser = new NormalizedSnapshot("USD", null, List.of(new NormalizedTier("pro", 1, perUser, Set.of("f1"))));
        NormalizedSnapshot snapDiffAnnual = new NormalizedSnapshot("USD", null, List.of(new NormalizedTier("pro", 1, diffAnnual, Set.of("f1"))));
        NormalizedSnapshot snapNullAnnual = new NormalizedSnapshot("USD", null, List.of(new NormalizedTier("pro", 1, nullAnnual, Set.of("f1"))));
        NormalizedSnapshot snapDiffFeatures = new NormalizedSnapshot("USD", null, List.of(new NormalizedTier("pro", 1, flat, Set.of("f2"))));

        assertFalse(consensusChecker.agree(snapFlat, snapPerUser));
        assertFalse(consensusChecker.agree(snapFlat, snapDiffAnnual));
        assertFalse(consensusChecker.agree(snapFlat, snapNullAnnual));
        assertFalse(consensusChecker.agree(snapFlat, snapDiffFeatures));
    }

    @Test
    @DisplayName("Different prices disagree")
    void priceMismatchDisagrees() {
        PlanTier tier49 = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());
        PlanTier tier39 = new PlanTier("Pro", new BigDecimal("39.00"), null, PricingModel.FLAT, "$39", List.of());

        NormalizedTier norm49 = new NormalizedTier("pro", 1, tier49, Set.of());
        NormalizedTier norm39 = new NormalizedTier("pro", 1, tier39, Set.of());

        NormalizedSnapshot snap49 = new NormalizedSnapshot("USD", null, List.of(norm49));
        NormalizedSnapshot snap39 = new NormalizedSnapshot("USD", null, List.of(norm39));

        assertFalse(consensusChecker.agree(snap49, snap39));
    }
}
