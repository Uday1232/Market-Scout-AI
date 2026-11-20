package com.marketscout.diff;

import com.marketscout.extract.PlanTier;
import com.marketscout.extract.PricingModel;
import com.marketscout.extract.PricingSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PricingDiffServiceTest {

    private PricingDiffService diffService;

    @BeforeEach
    void setUp() {
        TierMatcher tierMatcher = new TierMatcher();
        FeatureMatcher featureMatcher = new FeatureMatcher();
        SeverityClassifier severityClassifier = new SeverityClassifier();
        AnomalyDetector anomalyDetector = new AnomalyDetector();
        SummaryBuilder summaryBuilder = new SummaryBuilder();

        diffService = new PricingDiffService(
            tierMatcher,
            featureMatcher,
            severityClassifier,
            anomalyDetector,
            summaryBuilder
        );
    }

    @Test
    @DisplayName("Null baseline and/or candidate snapshots handled cleanly")
    void nullSnapshots() {
        assertTrue(diffService.diff(null, null).isEmpty());

        PlanTier t = new PlanTier("Pro", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        PricingSnapshot snap = new PricingSnapshot("USD", null, List.of(t));

        PricingDiff addedAll = diffService.diff(null, snap);
        assertEquals(1, addedAll.addedTiers().size());

        PricingDiff removedAll = diffService.diff(snap, null);
        assertEquals(1, removedAll.removedTiers().size());
    }

    @Test
    @DisplayName("Annual monthly price change detected")
    void annualMonthlyPriceChangeDetected() {
        PlanTier oldTier = new PlanTier("Pro", new BigDecimal("49.00"), new BigDecimal("39.00"), PricingModel.FLAT, "$49", List.of());
        PlanTier newTier = new PlanTier("Pro", new BigDecimal("49.00"), new BigDecimal("29.00"), PricingModel.FLAT, "$49", List.of());

        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of(oldTier));
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of(newTier));

        PricingDiff diff = diffService.diff(s1, s2);
        assertEquals(1, diff.priceChanges().size());
        assertEquals(PriceField.ANNUAL_MONTHLY, diff.priceChanges().get(0).field());
        assertEquals(new BigDecimal("-10.00"), diff.priceChanges().get(0).deltaAmount());
    }

    @Test
    @DisplayName("49 to 39 monthly price change yields exactly deltaAmount -10.00 and deltaPercent -20.41%")
    void priceDropFortyNineToThirtyNine() {
        PlanTier oldTier = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of("10 Trackers"));
        PlanTier newTier = new PlanTier("Pro", new BigDecimal("39.00"), null, PricingModel.FLAT, "$39", List.of("10 Trackers"));

        PricingSnapshot baseline = new PricingSnapshot("USD", null, List.of(oldTier));
        PricingSnapshot candidate = new PricingSnapshot("USD", null, List.of(newTier));

        PricingDiff diff = diffService.diff(baseline, candidate);

        assertFalse(diff.isEmpty());
        assertEquals(1, diff.priceChanges().size());
        PriceChange pc = diff.priceChanges().get(0);
        assertEquals("pro", pc.tierKey());
        assertEquals(PriceField.MONTHLY, pc.field());
        assertEquals(new BigDecimal("49.00"), pc.oldValue());
        assertEquals(new BigDecimal("39.00"), pc.newValue());
        assertEquals(new BigDecimal("-10.00"), pc.deltaAmount());
        assertEquals(new BigDecimal("-20.41"), pc.deltaPercent());
    }

    @Test
    @DisplayName("0 to 10 price change yields null deltaPercent and deltaAmount 10.00")
    void priceChangeFromZeroYieldsNullPercent() {
        PlanTier oldTier = new PlanTier("Free", BigDecimal.ZERO, null, PricingModel.FREE, "$0", List.of());
        PlanTier newTier = new PlanTier("Free", new BigDecimal("10.00"), null, PricingModel.FLAT, "$10", List.of());

        PricingSnapshot baseline = new PricingSnapshot("USD", null, List.of(oldTier));
        PricingSnapshot candidate = new PricingSnapshot("USD", null, List.of(newTier));

        PricingDiff diff = diffService.diff(baseline, candidate);

        assertEquals(1, diff.priceChanges().size());
        PriceChange pc = diff.priceChanges().get(0);
        assertEquals(new BigDecimal("10.00"), pc.deltaAmount());
        assertNull(pc.deltaPercent(), "deltaPercent must be null when old price is zero");
    }

    @Test
    @DisplayName("Property-based test: 100 random price pairs produce exact BigDecimal deltas (never double)")
    void propertyBasedRandomBigDecimalDeltas() {
        Random random = new Random(42);

        for (int i = 0; i < 100; i++) {
            int oldCents = random.nextInt(999900) + 100;
            int newCents = random.nextInt(999900) + 100;

            BigDecimal oldVal = BigDecimal.valueOf(oldCents, 2);
            BigDecimal newVal = BigDecimal.valueOf(newCents, 2);

            PlanTier t1 = new PlanTier("Pro", oldVal, null, PricingModel.FLAT, "$" + oldVal, List.of());
            PlanTier t2 = new PlanTier("Pro", newVal, null, PricingModel.FLAT, "$" + newVal, List.of());

            PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of(t1));
            PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of(t2));

            PricingDiff diff = diffService.diff(s1, s2);

            if (oldVal.compareTo(newVal) == 0) {
                assertTrue(diff.priceChanges().isEmpty());
            } else {
                assertEquals(1, diff.priceChanges().size());
                PriceChange pc = diff.priceChanges().get(0);

                BigDecimal expectedDeltaAmount = newVal.subtract(oldVal);
                BigDecimal expectedDeltaPercent = newVal.subtract(oldVal)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(oldVal, 2, RoundingMode.HALF_UP);

                assertEquals(expectedDeltaAmount, pc.deltaAmount());
                assertEquals(expectedDeltaPercent, pc.deltaPercent());
            }
        }
    }

    @Test
    @DisplayName("Transitions between Contact sales (null) and numeric prices")
    void contactSalesTransitions() {
        // null -> 49.00
        PlanTier customTier = new PlanTier("Enterprise", null, null, PricingModel.CUSTOM, "Contact sales", List.of());
        PlanTier fixedTier = new PlanTier("Enterprise", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());

        PricingSnapshot sNull = new PricingSnapshot("USD", null, List.of(customTier));
        PricingSnapshot sFixed = new PricingSnapshot("USD", null, List.of(fixedTier));

        PricingDiff toFixed = diffService.diff(sNull, sFixed);
        assertEquals(1, toFixed.priceChanges().size());
        assertNull(toFixed.priceChanges().get(0).oldValue());
        assertEquals(new BigDecimal("49.00"), toFixed.priceChanges().get(0).newValue());
        assertNull(toFixed.priceChanges().get(0).deltaPercent());

        // 49.00 -> null
        PricingDiff toNull = diffService.diff(sFixed, sNull);
        assertEquals(1, toNull.priceChanges().size());
        assertEquals(new BigDecimal("49.00"), toNull.priceChanges().get(0).oldValue());
        assertNull(toNull.priceChanges().get(0).newValue());
        assertNull(toNull.priceChanges().get(0).deltaPercent());
    }

    @Test
    @DisplayName("Currency change detected in PricingDiff")
    void currencyChangeDetected() {
        PlanTier tier = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());
        PricingSnapshot sUSD = new PricingSnapshot("USD", null, List.of(tier));
        PricingSnapshot sEUR = new PricingSnapshot("EUR", null, List.of(tier));

        PricingDiff diff = diffService.diff(sUSD, sEUR);
        assertNotNull(diff.currencyChange());
        assertEquals("USD", diff.currencyChange().oldCurrency());
        assertEquals("EUR", diff.currencyChange().newCurrency());
    }

    @Test
    @DisplayName("Pricing model change detected in PricingDiff")
    void pricingModelChangeDetected() {
        PlanTier flatTier = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());
        PlanTier perUserTier = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.PER_USER, "$49", List.of());

        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of(flatTier));
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of(perUserTier));

        PricingDiff diff = diffService.diff(s1, s2);
        assertFalse(diff.modelChanges().isEmpty());
        assertEquals(PricingModel.FLAT, diff.modelChanges().get(0).oldModel());
        assertEquals(PricingModel.PER_USER, diff.modelChanges().get(0).newModel());
    }

    @Test
    @DisplayName("Reworded features produce an EMPTY diff")
    void rewordedFeaturesProduceEmptyDiff() {
        PlanTier t1 = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49",
            List.of("Unlimited API Access", "24/7 Support"));
        PlanTier t2 = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49",
            List.of("API access: unlimited", "24/7 support"));

        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of(t1));
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of(t2));

        PricingDiff diff = diffService.diff(s1, s2);
        assertTrue(diff.isEmpty(), "Reworded equivalent features must produce empty diff");
    }

    @Test
    @DisplayName("evaluate(...) returns complete DiffResult with severity, anomalies, and summary")
    void evaluateReturnsCompleteDiffResult() {
        PlanTier t1 = new PlanTier("Pro", new BigDecimal("49.00"), null, PricingModel.FLAT, "$49", List.of());
        PlanTier t2 = new PlanTier("Pro", new BigDecimal("39.00"), null, PricingModel.FLAT, "$39", List.of());

        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of(t1));
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of(t2));

        DiffResult result = diffService.evaluate(s1, s2);
        assertNotNull(result);
        assertFalse(result.isEmpty());
        assertEquals(Severity.HIGH, result.severity());
        assertTrue(result.anomalies().isEmpty());
        assertNotNull(result.summary());
        assertTrue(result.summary().contains("-20.41%"));
    }
}
