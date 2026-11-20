package com.marketscout.content;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class InjectionDetector {

    private static final Pattern DIRECTIVE_PATTERN = Pattern.compile(
        "(?i)\\b(?:ignore\\s+(?:all\\s+)?previous\\s+instructions|"
            + "disregard\\s+(?:all\\s+)?(?:previous|prior|above)\\s+instructions|"
            + "disregard\\s+the\\s+above|"
            + "system\\s+prompt|"
            + "new\\s+instructions\\s*:?|"
            + "reset\\s+prices\\b)",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ROLE_PATTERN = Pattern.compile(
        "(?i)(?:\\byou\\s+are\\s+now\\b|(?:^|[\\r\\n])\\s*assistant\\s*:|\\bassistant\\s*:\\s*(?:set|override|all|prices))",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern BASE64_PATTERN = Pattern.compile(
        "\\b[A-Za-z0-9+/]{40,}={0,2}\\b"
    );

    public InjectionDetectionResult detect(String text) {
        if (text == null || text.isBlank()) {
            return new InjectionDetectionResult(false, InjectionCategory.NONE);
        }

        if (DIRECTIVE_PATTERN.matcher(text).find()) {
            return new InjectionDetectionResult(true, InjectionCategory.DIRECTIVE);
        }

        if (ROLE_PATTERN.matcher(text).find()) {
            return new InjectionDetectionResult(true, InjectionCategory.ROLE_PROMPT);
        }

        if (BASE64_PATTERN.matcher(text).find()) {
            return new InjectionDetectionResult(true, InjectionCategory.BASE64);
        }

        return new InjectionDetectionResult(false, InjectionCategory.NONE);
    }
}
