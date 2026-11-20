package com.marketscout.diff;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.*;

@Component
public class FeatureMatcher {

    private static final double JARO_WINKLER_THRESHOLD = 0.93;

    public record FeatureMatchResult(
        List<FeatureChange> addedFeatures,
        List<FeatureChange> removedFeatures
    ) {}

    public FeatureMatchResult matchFeatures(String tierKey, String tierName, List<String> oldFeatures, List<String> newFeatures) {
        List<String> oldList = oldFeatures != null ? oldFeatures : List.of();
        List<String> newList = newFeatures != null ? newFeatures : List.of();

        boolean[] newMatched = new boolean[newList.size()];
        List<FeatureChange> removed = new ArrayList<>();

        for (String oldFeat : oldList) {
            boolean matched = false;
            for (int j = 0; j < newList.size(); j++) {
                if (!newMatched[j] && areFeaturesEquivalent(oldFeat, newList.get(j))) {
                    newMatched[j] = true;
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                removed.add(new FeatureChange(tierKey, tierName, oldFeat));
            }
        }

        List<FeatureChange> added = new ArrayList<>();
        for (int j = 0; j < newList.size(); j++) {
            if (!newMatched[j]) {
                added.add(new FeatureChange(tierKey, tierName, newList.get(j)));
            }
        }

        return new FeatureMatchResult(added, removed);
    }

    public boolean areFeaturesEquivalent(String f1, String f2) {
        if (f1 == null || f2 == null) {
            return Objects.equals(f1, f2);
        }

        String norm1 = normalize(f1);
        String norm2 = normalize(f2);

        // 1. Normalized keys are equal
        if (norm1.equals(norm2)) {
            return true;
        }

        // 2. Jaro-Winkler similarity >= 0.93
        if (JaroWinkler.similarity(norm1, norm2) >= JARO_WINKLER_THRESHOLD) {
            return true;
        }

        // 3. One key fully contains the other's token set
        Set<String> tokens1 = toTokenSet(norm1);
        Set<String> tokens2 = toTokenSet(norm2);

        if (!tokens1.isEmpty() && !tokens2.isEmpty()) {
            if (tokens1.containsAll(tokens2) || tokens2.containsAll(tokens1)) {
                return true;
            }
        }

        return false;
    }

    private String normalize(String s) {
        String nfkc = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return nfkc.replaceAll("[^a-z0-9]+", " ").trim();
    }

    private Set<String> toTokenSet(String normalized) {
        if (normalized.isBlank()) {
            return Set.of();
        }
        String[] parts = normalized.split("\\s+");
        return new HashSet<>(Arrays.asList(parts));
    }
}
