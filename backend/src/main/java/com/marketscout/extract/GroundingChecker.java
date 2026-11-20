package com.marketscout.extract;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class GroundingChecker {

    private static final Pattern NUMERIC_PATTERN = Pattern.compile("[0-9]+(?:[.,][0-9]+)*");
    private static final Pattern TOKEN_SPLIT_PATTERN = Pattern.compile("[^\\p{Alnum}]+");

    public void checkGrounding(PricingSnapshot snapshot, String sourceMarkdown) {
        if (snapshot == null) {
            throw new UngroundedContentException("Snapshot must not be null");
        }
        if (sourceMarkdown == null || sourceMarkdown.isBlank()) {
            throw new UngroundedContentException("Source markdown must not be blank for grounding check");
        }

        List<String> sourceTokens = tokenize(sourceMarkdown);
        Set<BigDecimal> sourceNumericValues = extractNumericValues(sourceMarkdown);

        for (PlanTier tier : snapshot.tiers()) {
            // Ground tier name
            if (!isTextGrounded(tier.name(), sourceTokens)) {
                throw new UngroundedContentException("Ungrounded tier name: '" + tier.name() + "'");
            }

            // Ground monthly price
            if (tier.monthlyPrice() != null) {
                if (!isPriceGrounded(tier.monthlyPrice(), sourceNumericValues)) {
                    throw new UngroundedContentException("Ungrounded monthly price: " + tier.monthlyPrice() + " for tier: " + tier.name());
                }
            }

            // Ground annual monthly price
            if (tier.annualMonthlyPrice() != null) {
                if (!isPriceGrounded(tier.annualMonthlyPrice(), sourceNumericValues)) {
                    throw new UngroundedContentException("Ungrounded annual monthly price: " + tier.annualMonthlyPrice() + " for tier: " + tier.name());
                }
            }

            // Ground features
            if (tier.features() != null) {
                for (String feature : tier.features()) {
                    if (!feature.isBlank() && !isTextGrounded(feature, sourceTokens)) {
                        throw new UngroundedContentException("Ungrounded feature: '" + feature + "' in tier: " + tier.name());
                    }
                }
            }
        }
    }

    private boolean isPriceGrounded(BigDecimal price, Set<BigDecimal> sourceValues) {
        for (BigDecimal sourceVal : sourceValues) {
            if (price.compareTo(sourceVal) == 0) {
                return true;
            }
        }
        return false;
    }

    private boolean isTextGrounded(String candidateText, List<String> sourceTokens) {
        List<String> candidateTokens = tokenize(candidateText);
        if (candidateTokens.isEmpty()) {
            return true;
        }

        // 1. Contiguous match
        if (containsContiguous(sourceTokens, candidateTokens)) {
            return true;
        }

        // 2. >= 90% window match
        return containsFuzzyWindow(sourceTokens, candidateTokens, 0.90);
    }

    private boolean containsContiguous(List<String> source, List<String> target) {
        int targetSize = target.size();
        int maxStart = source.size() - targetSize;
        for (int i = 0; i <= maxStart; i++) {
            boolean match = true;
            for (int j = 0; j < targetSize; j++) {
                if (!source.get(i + j).equals(target.get(j))) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return true;
            }
        }
        return false;
    }

    private boolean containsFuzzyWindow(List<String> source, List<String> target, double threshold) {
        int m = target.size();
        if (m == 0) {
            return true;
        }

        int windowSize = Math.max(m + 4, (int) Math.ceil(m * 1.3));
        int requiredMatches = (int) Math.ceil(m * threshold);

        for (int i = 0; i <= source.size() - Math.min(source.size(), windowSize); i++) {
            int end = Math.min(source.size(), i + windowSize);
            List<String> window = source.subList(i, end);

            // Count matching tokens
            Map<String, Integer> windowCounts = new HashMap<>();
            for (String tok : window) {
                windowCounts.put(tok, windowCounts.getOrDefault(tok, 0) + 1);
            }

            int matched = 0;
            for (String targetTok : target) {
                int count = windowCounts.getOrDefault(targetTok, 0);
                if (count > 0) {
                    matched++;
                    windowCounts.put(targetTok, count - 1);
                }
            }

            if (matched >= requiredMatches) {
                return true;
            }
        }
        return false;
    }

    private List<String> tokenize(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        String[] tokens = TOKEN_SPLIT_PATTERN.split(normalized);
        List<String> result = new ArrayList<>();
        for (String t : tokens) {
            if (!t.isBlank()) {
                result.add(t);
            }
        }
        return result;
    }

    private Set<BigDecimal> extractNumericValues(String text) {
        Set<BigDecimal> values = new HashSet<>();
        Matcher matcher = NUMERIC_PATTERN.matcher(text);

        while (matcher.find()) {
            String raw = matcher.group();
            // Try US format: comma thousands, dot decimal
            try {
                String usStr = raw.replace(",", "");
                values.add(new BigDecimal(usStr));
            } catch (Exception ignored) {}

            // Try EU format: dot thousands, comma decimal
            try {
                String euStr = raw.replace(".", "").replace(",", ".");
                values.add(new BigDecimal(euStr));
            } catch (Exception ignored) {}
        }

        return values;
    }
}
