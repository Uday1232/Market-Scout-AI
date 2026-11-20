package com.marketscout.extract;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class BoundsValidator {

    private static final BigDecimal MIN_PRICE = BigDecimal.ZERO;
    private static final BigDecimal MAX_PRICE = new BigDecimal("1000000.00");
    private static final int MAX_TIERS = 12;
    private static final int MAX_FEATURES_PER_TIER = 50;
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_FEATURE_LENGTH = 150;
    private static final int MAX_BILLING_NOTE_LENGTH = 200;
    private static final int MAX_PRICE_TEXT_LENGTH = 100;

    private static final Pattern DISALLOWED_CHARS = Pattern.compile("[<>\\p{Cntrl}]");

    private static final Set<String> ALLOWED_CURRENCIES = Currency.getAvailableCurrencies()
        .stream()
        .map(Currency::getCurrencyCode)
        .collect(Collectors.toUnmodifiableSet());

    public void validate(PricingSnapshot snapshot) {
        if (snapshot == null) {
            throw new ValidationBoundsException("Snapshot must not be null");
        }

        // Validate currency
        if (snapshot.currency() != null) {
            if (!ALLOWED_CURRENCIES.contains(snapshot.currency())) {
                throw new ValidationBoundsException("Invalid currency code not in ISO allowlist: " + snapshot.currency());
            }
        }

        // Validate billing note
        if (snapshot.billingNote() != null) {
            if (snapshot.billingNote().length() > MAX_BILLING_NOTE_LENGTH) {
                throw new ValidationBoundsException("Billing note exceeds max length of " + MAX_BILLING_NOTE_LENGTH);
            }
            assertNoDisallowedCharacters("billingNote", snapshot.billingNote());
        }

        // Validate tiers
        if (snapshot.tiers() == null) {
            throw new ValidationBoundsException("Tiers list must not be null");
        }
        if (snapshot.tiers().size() > MAX_TIERS) {
            throw new ValidationBoundsException("Tiers count (" + snapshot.tiers().size() + ") exceeds maximum of " + MAX_TIERS);
        }

        for (PlanTier tier : snapshot.tiers()) {
            validateTier(tier);
        }
    }

    private void validateTier(PlanTier tier) {
        if (tier == null) {
            throw new ValidationBoundsException("Tier must not be null");
        }

        if (tier.pricingModel() == null) {
            throw new ValidationBoundsException("Pricing model must not be null");
        }

        // Tier name
        if (tier.name() == null || tier.name().isBlank()) {
            throw new ValidationBoundsException("Tier name must not be blank");
        }
        if (tier.name().length() > MAX_NAME_LENGTH) {
            throw new ValidationBoundsException("Tier name exceeds max length of " + MAX_NAME_LENGTH + ": " + tier.name());
        }
        assertNoDisallowedCharacters("name", tier.name());

        // Price text
        if (tier.priceText() != null) {
            if (tier.priceText().length() > MAX_PRICE_TEXT_LENGTH) {
                throw new ValidationBoundsException("Price text exceeds max length of " + MAX_PRICE_TEXT_LENGTH);
            }
            assertNoDisallowedCharacters("priceText", tier.priceText());
        }

        // Prices
        validatePrice("monthlyPrice", tier.monthlyPrice());
        validatePrice("annualMonthlyPrice", tier.annualMonthlyPrice());

        // Features
        if (tier.features() == null) {
            throw new ValidationBoundsException("Features list must not be null for tier: " + tier.name());
        }
        if (tier.features().size() > MAX_FEATURES_PER_TIER) {
            throw new ValidationBoundsException("Features count (" + tier.features().size() + ") exceeds maximum of " + MAX_FEATURES_PER_TIER + " for tier: " + tier.name());
        }
        for (String feature : tier.features()) {
            if (feature == null) {
                throw new ValidationBoundsException("Feature entry must not be null in tier: " + tier.name());
            }
            if (feature.length() > MAX_FEATURE_LENGTH) {
                throw new ValidationBoundsException("Feature exceeds max length of " + MAX_FEATURE_LENGTH + ": " + feature);
            }
            assertNoDisallowedCharacters("feature", feature);
        }
    }

    private void validatePrice(String fieldName, BigDecimal price) {
        if (price == null) {
            return;
        }
        if (price.compareTo(MIN_PRICE) < 0 || price.compareTo(MAX_PRICE) > 0) {
            throw new ValidationBoundsException(fieldName + " (" + price + ") is outside allowed bounds [0, 1,000,000]");
        }
    }

    private void assertNoDisallowedCharacters(String field, String value) {
        if (DISALLOWED_CHARS.matcher(value).find()) {
            throw new ValidationBoundsException("Disallowed control characters or angle brackets detected in " + field);
        }
    }
}
