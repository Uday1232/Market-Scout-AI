package com.marketscout.diff;

import com.marketscout.extract.PlanTier;
import com.marketscout.extract.PricingSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.*;

@Component
public class PricingDiffService {

    private final TierMatcher tierMatcher;
    private final FeatureMatcher featureMatcher;
    private final SeverityClassifier severityClassifier;
    private final AnomalyDetector anomalyDetector;
    private final SummaryBuilder summaryBuilder;

    public PricingDiffService(
        TierMatcher tierMatcher,
        FeatureMatcher featureMatcher,
        SeverityClassifier severityClassifier,
        AnomalyDetector anomalyDetector,
        SummaryBuilder summaryBuilder
    ) {
        this.tierMatcher = tierMatcher;
        this.featureMatcher = featureMatcher;
        this.severityClassifier = severityClassifier;
        this.anomalyDetector = anomalyDetector;
        this.summaryBuilder = summaryBuilder;
    }

    public PricingDiff diff(PricingSnapshot baseline, PricingSnapshot candidate) {
        if (baseline == null && candidate == null) {
            return new PricingDiff(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, List.of());
        }
        if (baseline == null) {
            List<TierRef> added = candidate.tiers() != null
                ? candidate.tiers().stream().map(t -> new TierRef(toTierKey(t.name()), t.name())).toList()
                : List.of();
            return new PricingDiff(List.of(), added, List.of(), List.of(), List.of(), List.of(), null, List.of());
        }
        if (candidate == null) {
            List<TierRef> removed = baseline.tiers() != null
                ? baseline.tiers().stream().map(t -> new TierRef(toTierKey(t.name()), t.name())).toList()
                : List.of();
            return new PricingDiff(List.of(), List.of(), removed, List.of(), List.of(), List.of(), null, List.of());
        }

        // 1. Tier matching
        TierMatcher.MatchResult matchResult = tierMatcher.match(baseline.tiers(), candidate.tiers());

        List<PriceChange> priceChanges = new ArrayList<>();
        List<FeatureChange> addedFeatures = new ArrayList<>();
        List<FeatureChange> removedFeatures = new ArrayList<>();
        List<PricingModelChange> modelChanges = new ArrayList<>();

        // 2. Compare matched tiers
        for (Map.Entry<PlanTier, PlanTier> entry : matchResult.matchedPairs().entrySet()) {
            PlanTier oldTier = entry.getKey();
            PlanTier newTier = entry.getValue();
            String tierKey = toTierKey(newTier.name() != null ? newTier.name() : oldTier.name());
            String tierName = newTier.name() != null ? newTier.name() : oldTier.name();

            // Monthly price
            comparePrice(tierKey, tierName, PriceField.MONTHLY, oldTier.monthlyPrice(), newTier.monthlyPrice(), priceChanges);

            // Annual monthly price
            comparePrice(tierKey, tierName, PriceField.ANNUAL_MONTHLY, oldTier.annualMonthlyPrice(), newTier.annualMonthlyPrice(), priceChanges);

            // Pricing model
            if (oldTier.pricingModel() != newTier.pricingModel() && oldTier.pricingModel() != null && newTier.pricingModel() != null) {
                modelChanges.add(new PricingModelChange(tierKey, tierName, oldTier.pricingModel(), newTier.pricingModel()));
            }

            // Features
            FeatureMatcher.FeatureMatchResult fmr = featureMatcher.matchFeatures(tierKey, tierName, oldTier.features(), newTier.features());
            addedFeatures.addAll(fmr.addedFeatures());
            removedFeatures.addAll(fmr.removedFeatures());
        }

        // 3. Currency change
        CurrencyChange currencyChange = null;
        if (!Objects.equals(baseline.currency(), candidate.currency())) {
            currencyChange = new CurrencyChange(baseline.currency(), candidate.currency());
        }

        return new PricingDiff(
            priceChanges,
            matchResult.addedTiers(),
            matchResult.removedTiers(),
            matchResult.renamedTiers(),
            addedFeatures,
            removedFeatures,
            currencyChange,
            modelChanges
        );
    }

    public DiffResult evaluate(PricingSnapshot baseline, PricingSnapshot candidate) {
        return evaluate(baseline, candidate, DiffContext.EMPTY);
    }

    public DiffResult evaluate(PricingSnapshot baseline, PricingSnapshot candidate, DiffContext context) {
        PricingDiff diff = diff(baseline, candidate);
        Severity severity = severityClassifier.classify(baseline, candidate, diff);
        List<AnomalyCode> anomalies = anomalyDetector.detectAnomalies(baseline, candidate, diff, context);

        String currency = candidate != null && candidate.currency() != null
            ? candidate.currency()
            : (baseline != null ? baseline.currency() : "USD");
        String summary = summaryBuilder.buildSummary(diff, currency);

        boolean billingNoteChanged = baseline != null && candidate != null
            && !Objects.equals(baseline.billingNote(), candidate.billingNote());

        boolean isEmpty = diff.isEmpty() && !billingNoteChanged;

        return new DiffResult(diff, severity, anomalies, summary, isEmpty);
    }

    private void comparePrice(
        String tierKey,
        String tierName,
        PriceField field,
        BigDecimal oldPrice,
        BigDecimal newPrice,
        List<PriceChange> priceChanges
    ) {
        if (oldPrice == null && newPrice == null) {
            return;
        }

        if (oldPrice == null) {
            // Price added (e.g. Contact sales -> 49.00)
            priceChanges.add(new PriceChange(tierKey, tierName, field, null, newPrice, null, null));
            return;
        }

        if (newPrice == null) {
            // Price removed (e.g. 49.00 -> Contact sales)
            priceChanges.add(new PriceChange(tierKey, tierName, field, oldPrice, null, null, null));
            return;
        }

        if (oldPrice.compareTo(newPrice) != 0) {
            BigDecimal deltaAmount = newPrice.subtract(oldPrice);
            BigDecimal deltaPercent = null;

            if (oldPrice.compareTo(BigDecimal.ZERO) != 0) {
                deltaPercent = deltaAmount
                    .multiply(BigDecimal.valueOf(100))
                    .divide(oldPrice, 2, RoundingMode.HALF_UP);
            }

            priceChanges.add(new PriceChange(tierKey, tierName, field, oldPrice, newPrice, deltaAmount, deltaPercent));
        }
    }

    private String toTierKey(String name) {
        if (name == null) {
            return "";
        }
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }
}
