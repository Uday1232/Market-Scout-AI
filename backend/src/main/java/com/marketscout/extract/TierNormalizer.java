package com.marketscout.extract;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;

@Component
public class TierNormalizer {

    public NormalizedSnapshot normalize(PricingSnapshot snapshot) {
        if (snapshot == null) {
            return null;
        }

        List<PlanTier> tiers = snapshot.tiers() != null ? snapshot.tiers() : List.of();

        // 1. Identify tiers with positive monthly price and sort them to assign tier_rank
        List<PlanTier> paidTiers = tiers.stream()
            .filter(t -> t.monthlyPrice() != null && t.monthlyPrice().compareTo(BigDecimal.ZERO) > 0)
            .sorted(Comparator.comparing(PlanTier::monthlyPrice).thenComparing(PlanTier::name))
            .toList();

        Map<PlanTier, Integer> rankMap = new IdentityHashMap<>();
        for (int i = 0; i < paidTiers.size(); i++) {
            rankMap.put(paidTiers.get(i), i + 1);
        }

        // 2. Build NormalizedTier for each tier in original order
        List<NormalizedTier> normalizedTiers = new ArrayList<>();
        for (PlanTier tier : tiers) {
            String tierKey = toTierKey(tier.name());
            Integer rank = rankMap.get(tier);

            Set<String> normalizedFeatures = new LinkedHashSet<>();
            if (tier.features() != null) {
                for (String feature : tier.features()) {
                    if (feature != null && !feature.isBlank()) {
                        normalizedFeatures.add(toFeatureKey(feature));
                    }
                }
            }

            normalizedTiers.add(new NormalizedTier(tierKey, rank, tier, normalizedFeatures));
        }

        return new NormalizedSnapshot(snapshot.currency(), snapshot.billingNote(), normalizedTiers);
    }

    private String toTierKey(String name) {
        if (name == null) {
            return "";
        }
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    private String toFeatureKey(String feature) {
        String normalized = Normalizer.normalize(feature, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9]+", " ").trim();
    }
}
