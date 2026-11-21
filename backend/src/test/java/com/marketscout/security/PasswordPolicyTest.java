package com.marketscout.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    private final PasswordPolicy passwordPolicy = new PasswordPolicy();

    @Test
    @DisplayName("Accepts valid complex password between 12 and 128 characters")
    void acceptsValidPassword() {
        assertThatCode(() -> passwordPolicy.validate("Correct-Horse-Battery-Staple-99!", "alice@example.com"))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "12345678901", "Abcdef1234!"})
    @DisplayName("Rejects passwords shorter than 12 characters")
    void rejectsTooShortPassword(String shortPassword) {
        assertThatThrownBy(() -> passwordPolicy.validate(shortPassword, "alice@example.com"))
                .isInstanceOf(PasswordPolicyViolationException.class)
                .hasMessageContaining("at least 12 characters");
    }

    @Test
    @DisplayName("Rejects passwords longer than 128 characters")
    void rejectsTooLongPassword() {
        String longPassword = "A".repeat(129);
        assertThatThrownBy(() -> passwordPolicy.validate(longPassword, "alice@example.com"))
                .isInstanceOf(PasswordPolicyViolationException.class)
                .hasMessageContaining("at most 128 characters");
    }

    @Test
    @DisplayName("Rejects password equal to email (case-insensitive and trimmed)")
    void rejectsPasswordEqualToEmail() {
        assertThatThrownBy(() -> passwordPolicy.validate("alice@example.com", "alice@example.com"))
                .isInstanceOf(PasswordPolicyViolationException.class)
                .hasMessageContaining("equal to email");

        assertThatThrownBy(() -> passwordPolicy.validate("Alice@Example.COM", "alice@example.com"))
                .isInstanceOf(PasswordPolicyViolationException.class)
                .hasMessageContaining("equal to email");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "password1234",
            "123456789012",
            "admin1234567",
            "qwertyuiop12",
            "changeme1234",
            "letmein12345",
            "welcome12345",
            "marketscout1"
    })
    @DisplayName("Rejects passwords on the common passwords list")
    void rejectsCommonPasswords(String commonPassword) {
        assertThatThrownBy(() -> passwordPolicy.validate(commonPassword, "user@example.com"))
                .isInstanceOf(PasswordPolicyViolationException.class)
                .hasMessageContaining("common password");
    }
}
