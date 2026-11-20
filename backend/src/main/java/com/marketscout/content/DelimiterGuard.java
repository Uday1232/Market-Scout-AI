package com.marketscout.content;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class DelimiterGuard {

    private static final Pattern DELIMITER_PATTERN = Pattern.compile(
        "</?untrusted_content[^>]*>",
        Pattern.CASE_INSENSITIVE
    );

    public String sanitize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return DELIMITER_PATTERN.matcher(text).replaceAll("");
    }
}
