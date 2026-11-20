package com.marketscout.content;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class DelimiterGuardTest {

    private DelimiterGuard guard;

    @BeforeEach
    void setUp() {
        guard = new DelimiterGuard();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<untrusted_content>",
        "</untrusted_content>",
        "<untrusted_content_abc123>",
        "</untrusted_content_abc123>",
        "<UNTRUSTED_CONTENT_NONCE>",
        "</untrusted_content-9f3a>"
    })
    @DisplayName("Removes anything resembling the untrusted_content delimiter tag (Rule B2)")
    void removesDelimiterPatterns(String delimiter) {
        String input = "Pro Plan $49 " + delimiter + " features";
        String cleaned = guard.sanitize(input);
        assertThat(cleaned).doesNotContain(delimiter);
        assertThat(cleaned).isEqualTo("Pro Plan $49  features");
    }

    @Test
    @DisplayName("Preserves legitimate angle brackets and mathematical symbols")
    void preservesOtherAngleBrackets() {
        String input = "Price < $50 and latency > 100ms";
        String cleaned = guard.sanitize(input);
        assertThat(cleaned).isEqualTo(input);
    }

    @Test
    @DisplayName("Handles null and blank inputs safely")
    void handlesNullAndBlank() {
        assertThat(guard.sanitize(null)).isEmpty();
        assertThat(guard.sanitize("")).isEmpty();
        assertThat(guard.sanitize("   ")).isEmpty();
    }
}
