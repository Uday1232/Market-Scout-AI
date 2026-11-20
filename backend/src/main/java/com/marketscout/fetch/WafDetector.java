package com.marketscout.fetch;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public class WafDetector {

    public record WafResult(
        boolean blocked,
        Integer retryAfterSeconds
    ) {}

    public WafResult detect(int statusCode, Map<String, List<String>> headers, String body) {
        Integer retryAfterSeconds = extractRetryAfter(headers);

        if (statusCode == 429) {
            return new WafResult(true, retryAfterSeconds);
        }

        if (statusCode == 403 || statusCode == 503) {
            if (hasCloudflareHeaders(headers) || hasChallengeContent(body)) {
                return new WafResult(true, retryAfterSeconds);
            }
        }

        return new WafResult(false, null);
    }

    private boolean hasCloudflareHeaders(Map<String, List<String>> headers) {
        if (headers == null) {
            return false;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            if (key.equals("cf-ray") || key.equals("cf-mitigated") || key.equals("cf-chl-bypass")) {
                return true;
            }
            if (key.equals("server")) {
                for (String val : entry.getValue()) {
                    if (val.toLowerCase(Locale.ROOT).contains("cloudflare")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean hasChallengeContent(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        String lower = body.toLowerCase(Locale.ROOT);
        return lower.contains("<title>just a moment...</title>") ||
            lower.contains("just a moment...") ||
            lower.contains("attention required! | cloudflare") ||
            lower.contains("cf-challenge") ||
            lower.contains("challenge-platform") ||
            lower.contains("waf protection");
    }

    private Integer extractRetryAfter(Map<String, List<String>> headers) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase("Retry-After") && !entry.getValue().isEmpty()) {
                String val = entry.getValue().get(0).trim();
                try {
                    return Integer.parseInt(val);
                } catch (NumberFormatException ignored) {
                    // Could be HTTP-date, return default or null if unparseable
                }
            }
        }
        return null;
    }
}
