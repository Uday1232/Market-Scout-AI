package com.marketscout.alert;

import com.marketscout.change.ChangeEvent;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Component
public class AlertMessageBuilder {

    private final MessageSanitizer sanitizer;
    private final ObjectMapper objectMapper;

    public AlertMessageBuilder(MessageSanitizer sanitizer, ObjectMapper objectMapper) {
        this.sanitizer = sanitizer;
        this.objectMapper = objectMapper;
    }

    public String buildSlackPayload(ChangeEvent event, String competitorName, String appOrigin) {
        String sanitizedComp = sanitizer.sanitizeForSlack(competitorName, 100);
        String sanitizedSummary = sanitizer.sanitizeForSlack(event.getSummaryText(), 1000);
        String eventUrl = normalizeOrigin(appOrigin) + "/changes/" + event.getId();
        String severity = event.getSeverity() != null ? event.getSeverity() : "UNKNOWN";

        return buildSlackJson(sanitizedComp, severity, sanitizedSummary, eventUrl);
    }

    public String buildDiscordPayload(ChangeEvent event, String competitorName, String appOrigin) {
        String sanitizedComp = sanitizer.sanitizeForDiscord(competitorName, 100);
        String sanitizedSummary = sanitizer.sanitizeForDiscord(event.getSummaryText(), 1000);
        String eventUrl = normalizeOrigin(appOrigin) + "/changes/" + event.getId();
        String severity = event.getSeverity() != null ? event.getSeverity() : "UNKNOWN";

        return buildDiscordJson(sanitizedComp, severity, sanitizedSummary, eventUrl);
    }

    public String buildSampleSlackPayload(String appOrigin) {
        String eventUrl = normalizeOrigin(appOrigin) + "/changes/sample";
        return buildSlackJson(
                "Sample Competitor",
                "HIGH",
                "Starter: monthly price USD 10.00 to USD 20.00 (+100.00%)",
                eventUrl
        );
    }

    public String buildSampleDiscordPayload(String appOrigin) {
        String eventUrl = normalizeOrigin(appOrigin) + "/changes/sample";
        return buildDiscordJson(
                "Sample Competitor",
                "HIGH",
                "Starter: monthly price USD 10.00 to USD 20.00 (+100.00%)",
                eventUrl
        );
    }

    private String buildSlackJson(String compName, String severity, String summary, String url) {
        List<Map<String, Object>> blocks = new ArrayList<>();

        // Header block
        blocks.add(Map.of(
                "type", "header",
                "text", Map.of("type", "plain_text", "text", "MarketScout Pricing Alert")
        ));

        // Section fields: Competitor & Severity
        blocks.add(Map.of(
                "type", "section",
                "fields", List.of(
                        Map.of("type", "mrkdwn", "text", "*Competitor:*\n" + compName),
                        Map.of("type", "mrkdwn", "text", "*Severity:*\n" + severity)
                )
        ));

        // Section: Summary
        blocks.add(Map.of(
                "type", "section",
                "text", Map.of("type", "mrkdwn", "text", "*Summary:*\n" + summary)
        ));

        // Section: Link button / URL
        blocks.add(Map.of(
                "type", "section",
                "text", Map.of("type", "mrkdwn", "text", "<" + url + "|View Change in MarketScout>")
        ));

        try {
            return objectMapper.writeValueAsString(Map.of("blocks", blocks));
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize Slack payload", e);
        }
    }

    private String buildDiscordJson(String compName, String severity, String summary, String url) {
        int color = switch (severity.toUpperCase(Locale.ROOT)) {
            case "HIGH" -> 0xDC2626; // Red
            case "MEDIUM" -> 0xD97706; // Amber
            default -> 0x2563EB; // Blue
        };

        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", "MarketScout Pricing Alert: " + compName);
        embed.put("url", url);
        embed.put("color", color);
        embed.put("fields", List.of(
                Map.of("name", "Severity", "value", severity, "inline", true),
                Map.of("name", "Summary", "value", summary)
        ));
        embed.put("footer", Map.of("text", "MarketScout AI"));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("embeds", List.of(embed));
        payload.put("allowed_mentions", Map.of("parse", List.of()));

        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize Discord payload", e);
        }
    }

    private String normalizeOrigin(String origin) {
        if (origin == null || origin.isBlank()) {
            return "http://localhost:3000";
        }
        return origin.endsWith("/") ? origin.substring(0, origin.length() - 1) : origin;
    }
}
