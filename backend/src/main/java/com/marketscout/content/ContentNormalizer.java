package com.marketscout.content;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class ContentNormalizer {

    private static final Pattern ZERO_WIDTH_AND_BIDI = Pattern.compile(
        "[\\u200B-\\u200D\\uFEFF\\u2060\\u00AD\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u061C]"
    );

    private static final Pattern COPYRIGHT_WITH_YEAR = Pattern.compile(
        "(?i)^.*?(?:©|&copy;|\\(c\\)|copyright).*?\\b(?:19|20)\\d{2}\\b.*$"
    );

    private static final Pattern LAST_UPDATED = Pattern.compile(
        "(?i)^.*?(?:last\\s+updated|updated\\s+on)\\b.*$"
    );

    private static final Pattern BARE_TIMESTAMP = Pattern.compile(
        "^\\s*\\d{4}-\\d{2}-\\d{2}(?:[T\\s]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:?\\d{2})?)?\\s*$"
    );

    public String normalize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }

        // 1. Unicode NFKC normalization
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);

        // 2. Remove zero-width and bidirectional control characters
        normalized = ZERO_WIDTH_AND_BIDI.matcher(normalized).replaceAll("");

        // 3. Remove volatile lines (copyright with year, last updated, bare timestamps)
        String[] lines = normalized.split("\\r?\\n");
        List<String> preservedLines = new ArrayList<>();

        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (isVolatile(trimmed)) {
                continue;
            }
            // Collapse horizontal whitespace within the line
            String collapsed = rawLine.replaceAll("[ \\t]+", " ").trim();
            preservedLines.add(collapsed);
        }

        // 4. Collapse consecutive blank lines and assemble
        StringBuilder sb = new StringBuilder();
        boolean previousLineEmpty = false;

        for (String line : preservedLines) {
            if (line.isEmpty()) {
                previousLineEmpty = true;
            } else {
                if (!sb.isEmpty()) {
                    if (previousLineEmpty) {
                        sb.append("\n\n");
                    } else {
                        sb.append("\n");
                    }
                }
                sb.append(line);
                previousLineEmpty = false;
            }
        }

        return sb.toString().trim();
    }

    private boolean isVolatile(String trimmed) {
        if (trimmed.isEmpty()) {
            return false;
        }
        if (COPYRIGHT_WITH_YEAR.matcher(trimmed).matches()) {
            return true;
        }
        if (LAST_UPDATED.matcher(trimmed).matches()) {
            return true;
        }
        return BARE_TIMESTAMP.matcher(trimmed).matches();
    }
}
