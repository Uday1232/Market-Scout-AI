package com.marketscout.security;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

@Component
public class PasswordPolicy {

    private static final int MIN_LENGTH = 12;
    private static final int MAX_LENGTH = 128;

    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "password1234",
            "123456789012",
            "admin1234567",
            "qwertyuiop12",
            "changeme1234",
            "letmein12345",
            "welcome12345",
            "marketscout1",
            "administrator",
            "iloveyou1234",
            "monkey123456",
            "dragon123456",
            "master123456",
            "trustno11234",
            "sunshine1234",
            "princess1234",
            "football1234",
            "shadow123456"
    );

    public void validate(String password, String email) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new PasswordPolicyViolationException("Password must be at least " + MIN_LENGTH + " characters long.");
        }

        if (password.length() > MAX_LENGTH) {
            throw new PasswordPolicyViolationException("Password must be at most " + MAX_LENGTH + " characters long.");
        }

        if (email != null && !email.isBlank()) {
            String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
            String normalizedPassword = password.trim().toLowerCase(Locale.ROOT);
            if (normalizedPassword.equals(normalizedEmail)) {
                throw new PasswordPolicyViolationException("Password cannot be equal to email.");
            }
        }

        String lowerPassword = password.toLowerCase(Locale.ROOT);
        if (COMMON_PASSWORDS.contains(lowerPassword)) {
            throw new PasswordPolicyViolationException("Password is too common; choose a less common password.");
        }
    }
}
