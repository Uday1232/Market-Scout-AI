package com.marketscout.diff;

import com.marketscout.extract.PlanTier;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.*;

@Component
public class TierMatcher {

    private static final double RENAME_FEATURE_JACCARD_THRESHOLD = 0.60;
    private static final double RENAME_PRICE_AND_FEATURE_JACCARD_THRESHOLD = 0.40;

    public record MatchResult(
        Map<PlanTier, PlanTier> matchedPairs,
        List<TierRef> addedTiers,
        List<TierRef> removedTiers,
        List<TierRename> renamedTiers
    ) {}

    public MatchResult match(List<PlanTier> baselineTiers, List<PlanTier> candidateTiers) {
        List<PlanTier> oldList = baselineTiers != null ? baselineTiers : List.of();
        List<PlanTier> newList = candidateTiers != null ? candidateTiers : List.of();

        Map<PlanTier, PlanTier> matchedPairs = new LinkedHashMap<>();
        List<TierRename> renamedTiers = new ArrayList<>();

        boolean[] oldMatched = new boolean[oldList.size()];
        boolean[] newMatched = new boolean[newList.size()];

        // 1. Match by exact tier_key
        for (int i = 0; i < oldList.size(); i++) {
            PlanTier oldTier = oldList.get(i);
            String oldKey = toTierKey(oldTier.name());

            for (int j = 0; j < newList.size(); j++) {
                if (!newMatched[j]) {
                    PlanTier newTier = newList.get(j);
                    String newKey = toTierKey(newTier.name());

                    if (oldKey.equals(newKey)) {
                        oldMatched[i] = true;
                        newMatched[j] = true;
                        matchedPairs.put(oldTier, newTier);
                        break;
                    }
                }
            }
        }

        // 2. For unmatched old and new tiers, detect renames
        List<Integer> unmatchedOldIndices = new ArrayList<>();
        for (int i = 0; i < oldList.size(); i++) {
            if (!oldMatched[i]) {
                unmatchedOldIndices.add(i);
            }
        }

        List<Integer> unmatchedNewIndices = new ArrayList<>();
        for (int j = 0; j < newList.size(); j++) {
            if (!newMatched[j]) {
                unmatchedNewIndices.add(j);
            }
        }

        // Check pairs for renames
        record RenameCandidate(int oldIdx, int newIdx, double score) {}
        List<RenameCandidate> candidates = new ArrayList<>();

        for (int oldIdx : unmatchedOldIndices) {
            PlanTier oldTier = oldList.get(oldIdx);
            Set<String> oldFeatures = toNormalizedFeatureSet(oldTier.features());

            for (int newIdx : unmatchedNewIndices) {
                PlanTier newTier = newList.get(newIdx);
                Set<String> newFeatures = toNormalizedFeatureSet(newTier.features());

                double jaccard = computeJaccard(oldFeatures, newFeatures);

                boolean priceEqual = oldTier.monthlyPrice() != null
                    && newTier.monthlyPrice() != null
                    && oldTier.monthlyPrice().compareTo(newTier.monthlyPrice()) == 0;

                if (jaccard >= RENAME_FEATURE_JACCARD_THRESHOLD
                    || (priceEqual && jaccard >= RENAME_PRICE_AND_FEATURE_JACCARD_THRESHOLD)) {
                    candidates.add(new RenameCandidate(oldIdx, newIdx, jaccard));
                }
            }
        }

        // Sort candidates by score descending to match greedily
        candidates.sort(Comparator.comparingDouble(RenameCandidate::score).reversed());

        for (RenameCandidate c : candidates) {
            if (!oldMatched[c.oldIdx()] && !newMatched[c.newIdx()]) {
                oldMatched[c.oldIdx()] = true;
                newMatched[c.newIdx()] = true;

                PlanTier oldTier = oldList.get(c.oldIdx());
                PlanTier newTier = newList.get(c.newIdx());

                matchedPairs.put(oldTier, newTier);
                renamedTiers.add(new TierRename(
                    toTierKey(oldTier.name()),
                    oldTier.name(),
                    toTierKey(newTier.name()),
                    newTier.name(),
                    c.score()
                ));
            }
        }

        // 3. Collect removed and added tiers
        List<TierRef> removedTiers = new ArrayList<>();
        for (int i = 0; i < oldList.size(); i++) {
            if (!oldMatched[i]) {
                PlanTier oldTier = oldList.get(i);
                removedTiers.add(new TierRef(toTierKey(oldTier.name()), oldTier.name()));
            }
        }

        List<TierRef> addedTiers = new ArrayList<>();
        for (int j = 0; j < newList.size(); j++) {
            if (!newMatched[j]) {
                PlanTier newTier = newList.get(j);
                addedTiers.add(new TierRef(toTierKey(newTier.name()), newTier.name()));
            }
        }

        return new MatchResult(matchedPairs, addedTiers, removedTiers, renamedTiers);
    }

    private double computeJaccard(Set<String> s1, Set<String> s2) {
        if (s1.isEmpty() && s2.isEmpty()) {
            return 0.0;
        }
        Set<String> intersection = new HashSet<>(s1);
        intersection.retainAll(s2);

        Set<String> union = new HashSet<>(s1);
        union.addAll(s2);

        if (union.isEmpty()) {
            return 0.0;
        }
        return (double) intersection.size() / union.size();
    }

    private Set<String> toNormalizedFeatureSet(List<String> features) {
        if (features == null) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (String f : features) {
            if (f != null && !f.isBlank()) {
                String norm = Normalizer.normalize(f, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", " ").trim();
                if (!norm.isBlank()) {
                    result.add(norm);
                }
            }
        }
        return result;
    }

    private String toTierKey(String name) {
        if (name == null) {
            return "";
        }
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }
}
