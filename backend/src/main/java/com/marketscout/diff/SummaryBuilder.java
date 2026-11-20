package com.marketscout.diff;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Component
public class SummaryBuilder {

    private static final int MAX_STRING_LENGTH = 60;
    private static final Pattern DISALLOWED_CHARS = Pattern.compile("[<>`@\\p{Cntrl}]");

    public String buildSummary(PricingDiff diff, String currency) {
        if (diff == null || diff.isEmpty()) {
            return "No pricing changes detected.";
        }

        String curr = currency != null && !currency.isBlank() ? currency : "USD";
        List<String> parts = new ArrayList<>();

        // 1. Price changes
        if (diff.priceChanges() != null) {
            for (PriceChange pc : diff.priceChanges()) {
                String safeName = sanitizeAndTruncate(pc.tierName());
                String fieldName = pc.field() == PriceField.MONTHLY ? "monthly price" : "annual monthly price";

                if (pc.oldValue() != null && pc.newValue() != null && pc.deltaPercent() != null) {
                    String sign = pc.deltaPercent().compareTo(BigDecimal.ZERO) >= 0 ? "+" : "";
                    parts.add(String.format(
                        Locale.ROOT,
                        "%s: %s %s %.2f to %s %.2f (%s%.2f%%)",
                        safeName, fieldName, curr, pc.oldValue(), curr, pc.newValue(), sign, pc.deltaPercent()
                    ));
                } else if (pc.oldValue() == null && pc.newValue() != null) {
                    parts.add(String.format(Locale.ROOT, "%s: %s set to %s %.2f", safeName, fieldName, curr, pc.newValue()));
                } else if (pc.oldValue() != null && pc.newValue() == null) {
                    parts.add(String.format(Locale.ROOT, "%s: %s changed to Contact sales", safeName, fieldName));
                }
            }
        }

        // 2. Added tiers
        if (diff.addedTiers() != null) {
            for (TierRef tr : diff.addedTiers()) {
                parts.add(String.format("Tier %s added", sanitizeAndTruncate(tr.tierName())));
            }
        }

        // 3. Removed tiers
        if (diff.removedTiers() != null) {
            for (TierRef tr : diff.removedTiers()) {
                parts.add(String.format("Tier %s removed", sanitizeAndTruncate(tr.tierName())));
            }
        }

        // 4. Renamed tiers
        if (diff.renamedTiers() != null) {
            for (TierRename tr : diff.renamedTiers()) {
                parts.add(String.format("Tier %s renamed to %s",
                    sanitizeAndTruncate(tr.oldTierName()),
                    sanitizeAndTruncate(tr.newTierName())));
            }
        }

        // 5. Currency change
        if (diff.currencyChange() != null) {
            parts.add(String.format("Currency changed from %s to %s",
                sanitizeAndTruncate(diff.currencyChange().oldCurrency()),
                sanitizeAndTruncate(diff.currencyChange().newCurrency())));
        }

        // 6. Model changes
        if (diff.modelChanges() != null) {
            for (PricingModelChange mc : diff.modelChanges()) {
                parts.add(String.format("%s: pricing model changed from %s to %s",
                    sanitizeAndTruncate(mc.tierName()), mc.oldModel(), mc.newModel()));
            }
        }

        // 7. Feature changes
        if (diff.removedFeatures() != null) {
            for (FeatureChange fc : diff.removedFeatures()) {
                parts.add(String.format("%s: feature '%s' removed",
                    sanitizeAndTruncate(fc.tierName()), sanitizeAndTruncate(fc.feature())));
            }
        }

        if (diff.addedFeatures() != null) {
            for (FeatureChange fc : diff.addedFeatures()) {
                parts.add(String.format("%s: feature '%s' added",
                    sanitizeAndTruncate(fc.tierName()), sanitizeAndTruncate(fc.feature())));
            }
        }

        return String.join("; ", parts);
    }

    private String sanitizeAndTruncate(String input) {
        if (input == null) {
            return "";
        }
        String stripped = DISALLOWED_CHARS.matcher(input).replaceAll("").trim();
        if (stripped.length() > MAX_STRING_LENGTH) {
            return stripped.substring(0, MAX_STRING_LENGTH - 3) + "...";
        }
        return stripped;
    }
}
