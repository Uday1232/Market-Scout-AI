package com.marketscout.diff;

import com.marketscout.extract.PricingSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Objects;

@Component
public class SeverityClassifier {

    private static final BigDecimal TEN_PERCENT = new BigDecimal("10.00");

    public Severity classify(PricingSnapshot baseline, PricingSnapshot candidate, PricingDiff diff) {
        if (diff == null) {
            return Severity.LOW;
        }

        // 1. HIGH severity checks:
        // - Any monthly price change >= 10%
        // - A tier added or removed
        // - Currency changed
        // - Pricing model changed (e.g., paid to FREE or CUSTOM)
        if (diff.addedTiers() != null && !diff.addedTiers().isEmpty()) {
            return Severity.HIGH;
        }
        if (diff.removedTiers() != null && !diff.removedTiers().isEmpty()) {
            return Severity.HIGH;
        }
        if (diff.currencyChange() != null) {
            return Severity.HIGH;
        }
        if (diff.modelChanges() != null && !diff.modelChanges().isEmpty()) {
            return Severity.HIGH;
        }

        if (diff.priceChanges() != null) {
            for (PriceChange pc : diff.priceChanges()) {
                if (pc.field() == PriceField.MONTHLY) {
                    if (pc.deltaPercent() == null) {
                        // Null delta percent happens when old was 0 and new > 0, or old was null (Contact sales -> price),
                        // or new was null (price -> Contact sales). All of these are major changes (HIGH).
                        return Severity.HIGH;
                    }
                    if (pc.deltaPercent().abs().compareTo(TEN_PERCENT) >= 0) {
                        return Severity.HIGH;
                    }
                }
            }
        }

        // 2. MEDIUM severity checks:
        // - Price change under 10%
        // - A feature removed
        // - A tier renamed
        // - Annual monthly price change (when monthly didn't trigger HIGH)
        if (diff.renamedTiers() != null && !diff.renamedTiers().isEmpty()) {
            return Severity.MEDIUM;
        }
        if (diff.removedFeatures() != null && !diff.removedFeatures().isEmpty()) {
            return Severity.MEDIUM;
        }
        if (diff.priceChanges() != null) {
            for (PriceChange pc : diff.priceChanges()) {
                if (pc.field() == PriceField.MONTHLY) {
                    if (pc.deltaPercent() != null && pc.deltaPercent().abs().compareTo(TEN_PERCENT) < 0
                        && pc.deltaPercent().compareTo(BigDecimal.ZERO) != 0) {
                        return Severity.MEDIUM;
                    }
                } else if (pc.field() == PriceField.ANNUAL_MONTHLY) {
                    return Severity.MEDIUM;
                }
            }
        }

        // 3. LOW severity:
        // - Features added only
        // - Billing note changed
        // - Default
        return Severity.LOW;
    }
}
