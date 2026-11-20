package com.marketscout.content;

import org.springframework.stereotype.Component;

@Component
public class TruncationPolicy {

    public static final int MAX_CHARS = 32_000;
    private static final int LOOKBACK_WINDOW = 4_000;

    public TruncationResult apply(String text) {
        if (text == null || text.isBlank()) {
            return new TruncationResult("", false);
        }

        if (text.length() <= MAX_CHARS) {
            return new TruncationResult(text, false);
        }

        int cutIndex = -1;
        int searchStart = Math.max(0, MAX_CHARS - LOOKBACK_WINDOW);

        // Preference 1: Paragraph / block boundary (\n\n)
        int lastDoubleNewline = text.lastIndexOf("\n\n", MAX_CHARS);
        if (lastDoubleNewline >= searchStart) {
            cutIndex = lastDoubleNewline;
        } else {
            // Preference 2: Line boundary (\n)
            int lastSingleNewline = text.lastIndexOf("\n", MAX_CHARS);
            if (lastSingleNewline >= searchStart) {
                cutIndex = lastSingleNewline;
            } else {
                // Fallback: hard cut at MAX_CHARS
                cutIndex = MAX_CHARS;
            }
        }

        String truncatedContent = text.substring(0, cutIndex).trim();
        return new TruncationResult(truncatedContent, true);
    }
}
