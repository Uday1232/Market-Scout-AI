package com.marketscout.alert;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class MessageSanitizer {

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}&&[^\r\n\t]]");
    private static final Pattern MARKDOWN_LINK = Pattern.compile("\\[([^\\]]+)\\]\\((https?://[^)]+)\\)");
    private static final Pattern RAW_URL = Pattern.compile("https?://\\S+");

    public String sanitizeForSlack(String text, int maxLength) {
        if (text == null || text.isBlank()) {
            return "";
        }

        // 1. Strip control characters
        String cleaned = CONTROL_CHARS.matcher(text).replaceAll("");

        // 2. Truncate
        if (cleaned.length() > maxLength) {
            cleaned = cleaned.substring(0, maxLength);
        }

        // 3. Neutralize mass mentions
        cleaned = cleaned.replace("@everyone", "@ everyone")
                .replace("@here", "@ here");

        // 4. Neutralize markdown links [text](url) -> text ( url )
        cleaned = MARKDOWN_LINK.matcher(cleaned).replaceAll("$1 ( $2 )");

        // 5. Neutralize raw URLs
        cleaned = RAW_URL.matcher(cleaned).replaceAll(m -> m.group().replace("http://", "h_ttp://").replace("https://", "h_ttps://"));

        // 6. Escape Slack special characters &, <, >
        cleaned = cleaned.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");

        return cleaned;
    }

    public String sanitizeForDiscord(String text, int maxLength) {
        if (text == null || text.isBlank()) {
            return "";
        }

        // 1. Strip control characters
        String cleaned = CONTROL_CHARS.matcher(text).replaceAll("");

        // 2. Truncate
        if (cleaned.length() > maxLength) {
            cleaned = cleaned.substring(0, maxLength);
        }

        // 3. Neutralize mass mentions
        cleaned = cleaned.replace("@everyone", "@ everyone")
                .replace("@here", "@ here");

        // 4. Neutralize Discord mention tags <@...>, <#...>
        cleaned = cleaned.replaceAll("<@!?[0-9]+>", "<@ 0>")
                .replaceAll("<#[0-9]+>", "<# 0>");

        // 5. Neutralize markdown links [text](url) -> text ( url )
        cleaned = MARKDOWN_LINK.matcher(cleaned).replaceAll("$1 ( $2 )");

        // 6. Neutralize raw URLs
        cleaned = RAW_URL.matcher(cleaned).replaceAll(m -> m.group().replace("http://", "h_ttp://").replace("https://", "h_ttps://"));

        return cleaned;
    }
}
