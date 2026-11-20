package com.marketscout.content;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TruncationPolicyTest {

    private TruncationPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new TruncationPolicy();
    }

    @Test
    @DisplayName("Content within 32,000 characters is untouched and truncated=false")
    void withinLimitNotTruncated() {
        String smallText = "# Pricing Plans\n\nStarter: $0\nPro: $49";
        TruncationResult result = policy.apply(smallText);

        assertThat(result.truncated()).isFalse();
        assertThat(result.content()).isEqualTo(smallText);
    }

    @Test
    @DisplayName("Content exceeding 32,000 characters is truncated at a block boundary and truncated=true (Rule B7)")
    void exceedsLimitTruncatedAtBlockBoundary() {
        // Construct 40,000 chars with clear double-newline block boundaries
        StringBuilder sb = new StringBuilder();
        int blockNum = 1;
        while (sb.length() < 40_000) {
            sb.append("### Block ").append(blockNum++).append("\n");
            sb.append("This is an extensive paragraph describing competitor tier features and data.\n\n");
        }
        String largeText = sb.toString();
        assertThat(largeText.length()).isGreaterThan(TruncationPolicy.MAX_CHARS);

        TruncationResult result = policy.apply(largeText);

        assertThat(result.truncated()).isTrue();
        assertThat(result.content().length()).isLessThanOrEqualTo(TruncationPolicy.MAX_CHARS);
        // Clean cut at block boundary
        assertThat(result.content()).doesNotEndWith("### Block");
        assertThat(largeText).startsWith(result.content());
    }

    @Test
    @DisplayName("Content exceeding 32,000 characters cuts at single newline when no double newline in lookback")
    void exceedsLimitCutsAtSingleNewline() {
        StringBuilder sb = new StringBuilder();
        while (sb.length() < 31_000) {
            sb.append("A".repeat(100)).append("\n\n");
        }
        // Now append lines separated only by single newlines
        while (sb.length() < 35_000) {
            sb.append("SingleLine_").append(sb.length()).append("\n");
        }
        TruncationResult result = policy.apply(sb.toString());
        assertThat(result.truncated()).isTrue();
        assertThat(result.content().length()).isLessThanOrEqualTo(TruncationPolicy.MAX_CHARS);
    }

    @Test
    @DisplayName("Content exceeding 32,000 characters with no newlines falls back to hard cut at MAX_CHARS")
    void exceedsLimitHardCutWhenNoNewlines() {
        String giantWord = "X".repeat(35_000);
        TruncationResult result = policy.apply(giantWord);
        assertThat(result.truncated()).isTrue();
        assertThat(result.content().length()).isEqualTo(TruncationPolicy.MAX_CHARS);
    }

    @Test
    @DisplayName("Handles null and blank inputs safely")
    void handlesNullAndBlank() {
        TruncationResult nullRes = policy.apply(null);
        assertThat(nullRes.truncated()).isFalse();
        assertThat(nullRes.content()).isEmpty();

        TruncationResult blankRes = policy.apply("   ");
        assertThat(blankRes.truncated()).isFalse();
        assertThat(blankRes.content()).isEmpty();
    }
}
