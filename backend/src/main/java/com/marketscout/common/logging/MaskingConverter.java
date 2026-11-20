package com.marketscout.common.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

import java.util.regex.Pattern;

public class MaskingConverter extends MessageConverter {

    private static final Pattern BEARER_PATTERN = Pattern.compile("Bearer\\s+[A-Za-z0-9\\-._~+/]+=*", Pattern.CASE_INSENSITIVE);
    private static final Pattern AUTH_HEADER_PATTERN = Pattern.compile("(Authorization|Cookie|Set-Cookie):\\s*[^\\r\\n]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRET_KEY_PATTERN = Pattern.compile("(?i)(password|token|secret|key|apiKey)\\s*[:=]\\s*['\"]?([^\\s,'\"]+)");
    private static final Pattern SLACK_WEBHOOK_PATTERN = Pattern.compile("https://hooks\\.slack\\.com/services/[A-Za-z0-9/]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern DISCORD_WEBHOOK_PATTERN = Pattern.compile("https://(discord\\.com|discordapp\\.com)/api/webhooks/[A-Za-z0-9/]+", Pattern.CASE_INSENSITIVE);

    @Override
    public String convert(ILoggingEvent event) {
        String message = super.convert(event);
        if (message == null || message.isEmpty()) {
            return message;
        }
        return mask(message);
    }

    public static String mask(String input) {
        if (input == null) {
            return null;
        }
        String masked = BEARER_PATTERN.matcher(input).replaceAll("Bearer ***REDACTED***");
        masked = AUTH_HEADER_PATTERN.matcher(masked).replaceAll("$1: ***REDACTED***");
        masked = SECRET_KEY_PATTERN.matcher(masked).replaceAll("$1=***REDACTED***");
        masked = SLACK_WEBHOOK_PATTERN.matcher(masked).replaceAll("https://hooks.slack.com/services/***REDACTED***");
        masked = DISCORD_WEBHOOK_PATTERN.matcher(masked).replaceAll("https://$1/api/webhooks/***REDACTED***");
        return masked;
    }
}
