package com.marketscout.diff;

import java.util.List;

public record PricingDiff(
    List<PriceChange> priceChanges,
    List<TierRef> addedTiers,
    List<TierRef> removedTiers,
    List<TierRename> renamedTiers,
    List<FeatureChange> addedFeatures,
    List<FeatureChange> removedFeatures,
    CurrencyChange currencyChange,
    List<PricingModelChange> modelChanges
) {
    public PricingDiff(
        List<PriceChange> priceChanges,
        List<TierRef> addedTiers,
        List<TierRef> removedTiers,
        List<TierRename> renamedTiers,
        List<FeatureChange> addedFeatures,
        List<FeatureChange> removedFeatures,
        CurrencyChange currencyChange
    ) {
        this(priceChanges, addedTiers, removedTiers, renamedTiers, addedFeatures, removedFeatures, currencyChange, List.of());
    }

    public boolean isEmpty() {
        return (priceChanges == null || priceChanges.isEmpty())
            && (addedTiers == null || addedTiers.isEmpty())
            && (removedTiers == null || removedTiers.isEmpty())
            && (renamedTiers == null || renamedTiers.isEmpty())
            && (addedFeatures == null || addedFeatures.isEmpty())
            && (removedFeatures == null || removedFeatures.isEmpty())
            && currencyChange == null
            && (modelChanges == null || modelChanges.isEmpty());
    }
}
