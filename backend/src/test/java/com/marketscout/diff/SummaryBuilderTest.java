package com.marketscout.diff;

import com.marketscout.extract.PricingModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SummaryBuilderTest {

    private SummaryBuilder summaryBuilder;

    @BeforeEach
    void setUp() {
        summaryBuilder = new SummaryBuilder();
    }

    @Test
    @DisplayName("Summary returns default when diff is null or empty")
    void emptyOrNullDiff() {
        assertEquals("No pricing changes detected.", summaryBuilder.buildSummary(null, "USD"));
        PricingDiff empty = new PricingDiff(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null);
        assertEquals("No pricing changes detected.", summaryBuilder.buildSummary(empty, null));
    }

    @Test
    @DisplayName("Summary formats monthly price drop with percentage and currency")
    void formatMonthlyPriceDrop() {
        PricingDiff diff = new PricingDiff(
            List.of(new PriceChange("pro", "Pro", PriceField.MONTHLY, new BigDecimal("49.00"), new BigDecimal("39.00"),
                new BigDecimal("-10.00"), new BigDecimal("-20.41"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );

        String summary = summaryBuilder.buildSummary(diff, "USD");
        assertTrue(summary.contains("Pro: monthly price USD 49.00 to USD 39.00 (-20.41%)"));
    }

    @Test
    @DisplayName("Summary formats annual price and transitions to/from Contact sales")
    void formatOtherPriceChanges() {
        PricingDiff diff = new PricingDiff(
            List.of(
                new PriceChange("pro", "Pro", PriceField.ANNUAL_MONTHLY, new BigDecimal("40.00"), new BigDecimal("30.00"),
                    new BigDecimal("-10.00"), new BigDecimal("-25.00")),
                new PriceChange("enterprise", "Enterprise", PriceField.MONTHLY, null, new BigDecimal("99.00"), null, null),
                new PriceChange("custom", "Custom", PriceField.MONTHLY, new BigDecimal("150.00"), null, null, null)
            ),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );

        String summary = summaryBuilder.buildSummary(diff, "USD");
        assertTrue(summary.contains("annual monthly price"));
        assertTrue(summary.contains("Enterprise: monthly price set to USD 99.00"));
        assertTrue(summary.contains("Custom: monthly price changed to Contact sales"));
    }

    @Test
    @DisplayName("Summary formats all non-price change types: renames, currency, models, features")
    void formatAllChangeTypes() {
        PricingDiff diff = new PricingDiff(
            List.of(),
            List.of(new TierRef("enterprise", "Enterprise")),
            List.of(new TierRef("legacy", "Legacy Starter")),
            List.of(new TierRename("pro", "Pro Plan", "pro-plus", "Pro Plus", 0.8)),
            List.of(new FeatureChange("pro", "Pro", "AI Analytics")),
            List.of(new FeatureChange("pro", "Pro", "Phone support")),
            new CurrencyChange("USD", "EUR"),
            List.of(new PricingModelChange("pro", "Pro", PricingModel.FLAT, PricingModel.PER_USER))
        );

        String summary = summaryBuilder.buildSummary(diff, "EUR");
        assertTrue(summary.contains("Tier Enterprise added"));
        assertTrue(summary.contains("Tier Legacy Starter removed"));
        assertTrue(summary.contains("Tier Pro Plan renamed to Pro Plus"));
        assertTrue(summary.contains("Currency changed from USD to EUR"));
        assertTrue(summary.contains("Pro: pricing model changed from FLAT to PER_USER"));
        assertTrue(summary.contains("Pro: feature 'AI Analytics' added"));
        assertTrue(summary.contains("Pro: feature 'Phone support' removed"));
    }

    @Test
    @DisplayName("Summary strips angle brackets, backticks, @ signs, and control characters")
    void stripsDangerousCharacters() {
        String hostileName = "<script>alert(1)</script> `code` @channel \r\nPro";
        PricingDiff diff = new PricingDiff(
            List.of(new PriceChange("pro", hostileName, PriceField.MONTHLY, new BigDecimal("49.00"), new BigDecimal("39.00"),
                new BigDecimal("-10.00"), new BigDecimal("-20.41"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );

        String summary = summaryBuilder.buildSummary(diff, "USD");
        assertFalse(summary.contains("<"));
        assertFalse(summary.contains(">"));
        assertFalse(summary.contains("`"));
        assertFalse(summary.contains("@"));
        assertFalse(summary.contains("\r"));
        assertFalse(summary.contains("\n"));
    }

    @Test
    @DisplayName("Summary truncates long tier names to at most 60 characters")
    void truncatesLongTierNames() {
        String longName = "A".repeat(80);
        PricingDiff diff = new PricingDiff(
            List.of(new PriceChange("pro", longName, PriceField.MONTHLY, new BigDecimal("49.00"), new BigDecimal("39.00"),
                new BigDecimal("-10.00"), new BigDecimal("-20.41"))),
            List.of(), List.of(), List.of(), List.of(), List.of(), null
        );

        String summary = summaryBuilder.buildSummary(diff, "USD");
        assertFalse(summary.contains(longName));
        assertTrue(summary.contains("..."));
    }
}
