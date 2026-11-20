package com.marketscout.diff;

import com.marketscout.extract.PlanTier;
import com.marketscout.extract.PricingModel;
import com.marketscout.extract.PricingSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnomalyDetectorTest {

    private AnomalyDetector detector;

    @BeforeEach
    void setUp() {
        detector = new AnomalyDetector();
    }

    @Test
    @DisplayName("PRICE_TO_ZERO flagged when positive monthly price drops to 0")
    void priceToZeroAnomaly() {
        PricingDiff diff = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("49.00"), BigDecimal.ZERO,
                new BigDecimal("-49.00"), new BigDecimal("-100.00"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        List<AnomalyCode> anomalies = detector.detectAnomalies(s1, s2, diff, DiffContext.EMPTY);
        assertTrue(anomalies.contains(AnomalyCode.PRICE_TO_ZERO));
    }

    @Test
    @DisplayName("PRICE_DROP_OVER_80 boundary: 80.00% is NOT an anomaly; 80.01% IS an anomaly")
    void priceDropOver80Boundary() {
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        // 80.00% drop (100 -> 20): NOT an anomaly
        PricingDiff diff80 = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("100.00"), new BigDecimal("20.00"),
                new BigDecimal("-80.00"), new BigDecimal("-80.00"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        List<AnomalyCode> a80 = detector.detectAnomalies(s1, s2, diff80, DiffContext.EMPTY);
        assertFalse(a80.contains(AnomalyCode.PRICE_DROP_OVER_80), "80.00% drop must not be flagged");

        // 80.01% drop (100 -> 19.99): IS an anomaly
        PricingDiff diff8001 = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("100.00"), new BigDecimal("19.99"),
                new BigDecimal("-80.01"), new BigDecimal("-80.01"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        List<AnomalyCode> a8001 = detector.detectAnomalies(s1, s2, diff8001, DiffContext.EMPTY);
        assertTrue(a8001.contains(AnomalyCode.PRICE_DROP_OVER_80), "80.01% drop must be flagged as PRICE_DROP_OVER_80");
    }

    @Test
    @DisplayName("PRICE_RISE_OVER_300 boundary: 300.00% is NOT an anomaly; 300.01% IS an anomaly")
    void priceRiseOver300Boundary() {
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        // 300.00% rise (100 -> 400): NOT an anomaly
        PricingDiff diff300 = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("100.00"), new BigDecimal("400.00"),
                new BigDecimal("300.00"), new BigDecimal("300.00"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        List<AnomalyCode> a300 = detector.detectAnomalies(s1, s2, diff300, DiffContext.EMPTY);
        assertFalse(a300.contains(AnomalyCode.PRICE_RISE_OVER_300), "300.00% rise must not be flagged");

        // 300.01% rise (100 -> 400.01): IS an anomaly
        PricingDiff diff30001 = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("100.00"), new BigDecimal("400.01"),
                new BigDecimal("300.01"), new BigDecimal("300.01"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        List<AnomalyCode> a30001 = detector.detectAnomalies(s1, s2, diff30001, DiffContext.EMPTY);
        assertTrue(a30001.contains(AnomalyCode.PRICE_RISE_OVER_300), "300.01% rise must be flagged as PRICE_RISE_OVER_300");
    }

    @Test
    @DisplayName("TIER_COUNT_CHANGE_OVER_50_PERCENT boundary: 50.00% is NOT an anomaly; > 50% IS an anomaly")
    void tierCountChangeBoundary() {
        PlanTier t1 = new PlanTier("T1", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        PlanTier t2 = new PlanTier("T2", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        PlanTier t3 = new PlanTier("T3", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());
        PlanTier t4 = new PlanTier("T4", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of());

        // 4 tiers to 2 tiers (delta = 2, 2 / 4 = 50.00%): NOT an anomaly
        PricingSnapshot s4 = new PricingSnapshot("USD", null, List.of(t1, t2, t3, t4));
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of(t1, t2));
        PricingDiff emptyDiff = new PricingDiff(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null);

        List<AnomalyCode> a50 = detector.detectAnomalies(s4, s2, emptyDiff, DiffContext.EMPTY);
        assertFalse(a50.contains(AnomalyCode.TIER_COUNT_CHANGE_OVER_50_PERCENT));

        // 4 tiers to 1 tier (delta = 3, 3 / 4 = 75.00% > 50%): IS an anomaly
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of(t1));
        List<AnomalyCode> a75 = detector.detectAnomalies(s4, s1, emptyDiff, DiffContext.EMPTY);
        assertTrue(a75.contains(AnomalyCode.TIER_COUNT_CHANGE_OVER_50_PERCENT));

        // 2 tiers to 4 tiers (delta = 2, 2 / 2 = 100.00% > 50%): IS an anomaly
        List<AnomalyCode> a100 = detector.detectAnomalies(s2, s4, emptyDiff, DiffContext.EMPTY);
        assertTrue(a100.contains(AnomalyCode.TIER_COUNT_CHANGE_OVER_50_PERCENT));
    }

    @Test
    @DisplayName("ALL_PRICES_CHANGED flagged when 3 or more tiers all change monthly price")
    void allPricesChangedAnomaly() {
        PricingDiff diff = new PricingDiff(
            List.of(
                new PriceChange("starter", "Starter", PriceField.MONTHLY, new BigDecimal("10.00"), new BigDecimal("12.00"), new BigDecimal("2.00"), new BigDecimal("20.00")),
                new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("49.00"), new BigDecimal("55.00"), new BigDecimal("6.00"), new BigDecimal("12.24")),
                new PriceChange("team", "Team", PriceField.MONTHLY, new BigDecimal("99.00"), new BigDecimal("109.00"), new BigDecimal("10.00"), new BigDecimal("10.10"))
            ),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        List<AnomalyCode> anomalies = detector.detectAnomalies(s1, s2, diff, DiffContext.EMPTY);
        assertTrue(anomalies.contains(AnomalyCode.ALL_PRICES_CHANGED));
    }

    @Test
    @DisplayName("Pipeline flags mapped directly into anomaly codes")
    void pipelineFlagsMapped() {
        PricingDiff emptyDiff = new PricingDiff(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null);
        PricingSnapshot s1 = new PricingSnapshot("USD", null, List.of());
        PricingSnapshot s2 = new PricingSnapshot("USD", null, List.of());

        DiffContext context = new DiffContext(true, true, true);
        List<AnomalyCode> anomalies = detector.detectAnomalies(s1, s2, emptyDiff, context);

        assertTrue(anomalies.contains(AnomalyCode.SOURCE_TRUNCATED));
        assertTrue(anomalies.contains(AnomalyCode.INJECTION_SUSPECTED));
        assertTrue(anomalies.contains(AnomalyCode.EXTRACTION_UNSTABLE));
    }
}
