package com.marketscout.diff;

import com.marketscout.extract.PricingSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class AnomalyDetector {

    private static final BigDecimal EIGHTY_PERCENT_DROP = new BigDecimal("-80.00");
    private static final BigDecimal THREE_HUNDRED_PERCENT_RISE = new BigDecimal("300.00");

    public List<AnomalyCode> detectAnomalies(
        PricingSnapshot baseline,
        PricingSnapshot candidate,
        PricingDiff diff,
        DiffContext context
    ) {
        List<AnomalyCode> anomalies = new ArrayList<>();
        DiffContext ctx = context != null ? context : DiffContext.EMPTY;

        // Pipeline flags
        if (ctx.sourceTruncated()) {
            anomalies.add(AnomalyCode.SOURCE_TRUNCATED);
        }
        if (ctx.injectionSuspected()) {
            anomalies.add(AnomalyCode.INJECTION_SUSPECTED);
        }
        if (ctx.extractionUnstable()) {
            anomalies.add(AnomalyCode.EXTRACTION_UNSTABLE);
        }

        if (diff != null && diff.priceChanges() != null) {
            int monthlyPriceChangesCount = 0;
            boolean priceToZeroDetected = false;
            boolean dropOver80Detected = false;
            boolean riseOver300Detected = false;

            for (PriceChange pc : diff.priceChanges()) {
                if (pc.field() == PriceField.MONTHLY) {
                    monthlyPriceChangesCount++;

                    // PRICE_TO_ZERO: positive monthly price going to 0
                    if (pc.oldValue() != null && pc.oldValue().compareTo(BigDecimal.ZERO) > 0
                        && pc.newValue() != null && pc.newValue().compareTo(BigDecimal.ZERO) == 0) {
                        priceToZeroDetected = true;
                    }

                    // PRICE_DROP_OVER_80: strictly > 80% drop (deltaPercent < -80.00)
                    if (pc.deltaPercent() != null && pc.deltaPercent().compareTo(EIGHTY_PERCENT_DROP) < 0) {
                        dropOver80Detected = true;
                    }

                    // PRICE_RISE_OVER_300: strictly > 300% rise (deltaPercent > 300.00)
                    if (pc.deltaPercent() != null && pc.deltaPercent().compareTo(THREE_HUNDRED_PERCENT_RISE) > 0) {
                        riseOver300Detected = true;
                    }
                }
            }

            if (priceToZeroDetected) {
                anomalies.add(AnomalyCode.PRICE_TO_ZERO);
            }
            if (dropOver80Detected) {
                anomalies.add(AnomalyCode.PRICE_DROP_OVER_80);
            }
            if (riseOver300Detected) {
                anomalies.add(AnomalyCode.PRICE_RISE_OVER_300);
            }
            if (monthlyPriceChangesCount >= 3) {
                anomalies.add(AnomalyCode.ALL_PRICES_CHANGED);
            }
        }

        // TIER_COUNT_CHANGE_OVER_50_PERCENT
        if (baseline != null && baseline.tiers() != null && candidate != null && candidate.tiers() != null) {
            int oldTiers = baseline.tiers().size();
            int newTiers = candidate.tiers().size();

            if (oldTiers > 0) {
                double relChange = (double) Math.abs(newTiers - oldTiers) / oldTiers;
                // Strictly > 50% change (50.00% is NOT an anomaly)
                if (relChange > 0.5000001) {
                    anomalies.add(AnomalyCode.TIER_COUNT_CHANGE_OVER_50_PERCENT);
                }
            }
        }

        return anomalies;
    }
}
