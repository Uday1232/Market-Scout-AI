package com.marketscout.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class Argon2PasswordEncoderTest {

    private final PasswordEncoder passwordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    @Test
    @DisplayName("Encodes password with Argon2id and matches raw password")
    void encodesAndMatchesArgon2id() {
        String rawPassword = "SuperSecretPassword123!";
        String encoded = passwordEncoder.encode(rawPassword);

        assertThat(encoded).startsWith("$argon2id$");
        assertThat(encoded).isNotEqualTo(rawPassword);
        assertThat(passwordEncoder.matches(rawPassword, encoded)).isTrue();
        assertThat(passwordEncoder.matches("WrongPassword123!", encoded)).isFalse();
    }
}
