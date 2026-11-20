package com.marketscout.fetch;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

public class WebhookUrlPolicy {

    private final java.util.Set<String> customAllowedHosts;

    public WebhookUrlPolicy() {
        this.customAllowedHosts = null;
    }

    public WebhookUrlPolicy(java.util.Set<String> customAllowedHosts) {
        this.customAllowedHosts = customAllowedHosts;
    }

    public URI validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new UrlBlockedException("Webhook URL must not be blank");
        }

        if (rawUrl.contains("\\") || rawUrl.toLowerCase(Locale.ROOT).contains("%5c")) {
            throw new UrlBlockedException("Webhook URL must not contain backslashes");
        }

        URI uri;
        try {
            uri = new URI(rawUrl.trim());
        } catch (URISyntaxException e) {
            throw new UrlBlockedException("Invalid webhook URI: " + e.getMessage());
        }

        if (uri.getUserInfo() != null || rawUrl.contains("@")) {
            throw new UrlBlockedException("Webhook URL must not contain credentials");
        }

        String scheme = uri.getScheme();
        if (scheme == null || !scheme.equalsIgnoreCase("https")) {
            throw new UrlBlockedException("Webhook URL must use HTTPS");
        }

        int port = uri.getPort();
        if (customAllowedHosts == null && port != -1 && port != 443) {
            throw new UrlBlockedException("Webhook port must be 443, found: " + port);
        }

        String host = uri.getHost();
        if (host == null) {
            throw new UrlBlockedException("Webhook host is missing");
        }
        host = host.toLowerCase(Locale.ROOT);

        String path = uri.getPath();
        if (path == null) {
            path = "";
        }

        if (customAllowedHosts != null) {
            String hostPort = port != -1 ? host + ":" + port : host;
            if (!customAllowedHosts.contains(host) && !customAllowedHosts.contains(hostPort)) {
                throw new UrlBlockedException("Webhook host not allowed: " + host);
            }
            if (!path.startsWith("/services/") && !path.startsWith("/api/webhooks/")) {
                throw new UrlBlockedException("Webhook path must start with /services/ or /api/webhooks/");
            }
            return uri;
        }

        if (host.equals("hooks.slack.com")) {
            if (!path.startsWith("/services/")) {
                throw new UrlBlockedException("Slack webhook path must start with /services/");
            }
        } else if (host.equals("discord.com") || host.equals("discordapp.com")) {
            if (!path.startsWith("/api/webhooks/")) {
                throw new UrlBlockedException("Discord webhook path must start with /api/webhooks/");
            }
        } else {
            throw new UrlBlockedException("Webhook host not allowed: " + host);
        }

        return uri;
    }
}
