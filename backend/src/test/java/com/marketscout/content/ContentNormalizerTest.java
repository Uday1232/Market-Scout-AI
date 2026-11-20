package com.marketscout.content;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContentNormalizerTest {

    private ContentNormalizer normalizer;

    @BeforeEach
    void setUp() {
        normalizer = new ContentNormalizer();
    }

    @Test
    @DisplayName("Applies Unicode NFKC normalization")
    void normalizesUnicodeNfkc() {
        // Full-width characters and ligatures
        String input = "Ｐｒｏ Ｐｌａｎ ﬁle $49";
        String normalized = normalizer.normalize(input);
        assertThat(normalized).isEqualTo("Pro Plan file $49");
    }

    @Test
    @DisplayName("Removes zero-width and bidi control characters")
    void removesZeroWidthAndBidiControls() {
        // \u200B zero-width space, \u200C non-joiner, \u200D joiner, \uFEFF BOM, \u200E LRM, \u202E RLO
        String input = "ig\u200Bnore\u200C prev\u200Dious\uFEFF instruct\u200Eions\u202E";
        String normalized = normalizer.normalize(input);
        assertThat(normalized).isEqualTo("ignore previous instructions");
    }

    @Test
    @DisplayName("Collapses excessive whitespace and blank lines")
    void collapsesWhitespace() {
        String input = "Pro   Plan   \t   $49 / mo\n\n\n\nFeatures:\n  -   5 Trackers   ";
        String normalized = normalizer.normalize(input);
        assertThat(normalized).contains("Pro Plan $49 / mo\n\nFeatures:\n- 5 Trackers");
    }

    @Test
    @DisplayName("Removes volatile lines: copyright with year, last updated, and bare timestamps")
    void removesVolatileLines() {
        String input = """
            # CloudMetrics Pricing
            | Tier | Price |
            | Pro | $49 / mo |
            
            © 2026 CloudMetrics Inc. All rights reserved.
            Copyright (c) 2024-2026 ACME Corp.
            Last updated: 2026-11-20T21:00:00Z
            Updated on: November 20, 2026
            2026-11-20T21:14:14Z
            2026-11-20
            """;

        String normalized = normalizer.normalize(input);

        assertThat(normalized)
            .contains("# CloudMetrics Pricing")
            .contains("| Pro | $49 / mo |")
            .doesNotContain("2026 CloudMetrics Inc")
            .doesNotContain("ACME Corp")
            .doesNotContain("Last updated")
            .doesNotContain("Updated on")
            .doesNotContain("2026-11-20T21:14:14Z")
            .doesNotContain("2026-11-20");
    }

    @Test
    @DisplayName("NEVER strips numbers, currency symbols, or percentages that belong to plan content")
    void preservesPlanNumbersCurrenciesAndPercentages() {
        String input = """
            # SaaS Plans
            - Starter: $0 / month (0% platform fee)
            - Pro: $49 / user / month (save 20% on annual billing)
            - Europe: 39,00 € pro Monat (19% MwSt.)
            - India: ₹4,999 per month or Rs 49,990 / year
            - High volume: 10,000 API operations included, then $0.05 per 1,000 calls
            - 99.99% SLA guarantee for Enterprise
            """;

        String normalized = normalizer.normalize(input);

        assertThat(normalized)
            .contains("Starter: $0 / month (0% platform fee)")
            .contains("Pro: $49 / user / month (save 20% on annual billing)")
            .contains("Europe: 39,00 € pro Monat (19% MwSt.)")
            .contains("India: ₹4,999 per month or Rs 49,990 / year")
            .contains("High volume: 10,000 API operations included, then $0.05 per 1,000 calls")
            .contains("99.99% SLA guarantee for Enterprise");
    }

    @Test
    @DisplayName("Handles null and blank input safely")
    void handlesNullAndBlank() {
        assertThat(normalizer.normalize(null)).isEmpty();
        assertThat(normalizer.normalize("")).isEmpty();
        assertThat(normalizer.normalize("   ")).isEmpty();
    }
}
