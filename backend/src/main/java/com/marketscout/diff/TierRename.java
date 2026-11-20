package com.marketscout.diff;

public record TierRename(
    String oldTierKey,
    String oldTierName,
    String newTierKey,
    String newTierName,
    double confidence
) {
    public TierRename(String oldTierKey, String oldTierName, String newTierKey, String newTierName) {
        this(oldTierKey, oldTierName, newTierKey, newTierName, 1.0);
    }
}
