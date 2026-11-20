package com.marketscout.extract;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Component
public class ConsensusChecker {

    public boolean agree(NormalizedSnapshot a, NormalizedSnapshot b) {
        if (a == null || b == null) {
            return false;
        }

        // 1. Currency
        if (!Objects.equals(a.currency(), b.currency())) {
            return false;
        }

        // 2. Tiers count
        if (a.tiers() == null || b.tiers() == null) {
            return a.tiers() == b.tiers();
        }
        if (a.tiers().size() != b.tiers().size()) {
            return false;
        }

        // 3. Map tiers by tierKey
        Map<String, NormalizedTier> mapA = a.tiers().stream()
            .collect(Collectors.toMap(NormalizedTier::tierKey, t -> t, (first, second) -> first));
        Map<String, NormalizedTier> mapB = b.tiers().stream()
            .collect(Collectors.toMap(NormalizedTier::tierKey, t -> t, (first, second) -> first));

        if (!mapA.keySet().equals(mapB.keySet())) {
            return false;
        }

        for (String key : mapA.keySet()) {
            NormalizedTier tierA = mapA.get(key);
            NormalizedTier tierB = mapB.get(key);

            PlanTier rawA = tierA.rawTier();
            PlanTier rawB = tierB.rawTier();

            // Pricing model
            if (rawA.pricingModel() != rawB.pricingModel()) {
                return false;
            }

            // Monthly price
            if (!pricesEqual(rawA.monthlyPrice(), rawB.monthlyPrice())) {
                return false;
            }

            // Annual monthly price
            if (!pricesEqual(rawA.annualMonthlyPrice(), rawB.annualMonthlyPrice())) {
                return false;
            }

            // Feature sets (normalized feature keys)
            if (!tierA.normalizedFeatures().equals(tierB.normalizedFeatures())) {
                return false;
            }
        }

        return true;
    }

    private boolean pricesEqual(BigDecimal p1, BigDecimal p2) {
        if (p1 == null && p2 == null) {
            return true;
        }
        if (p1 == null || p2 == null) {
            return false;
        }
        return p1.compareTo(p2) == 0;
    }
}
