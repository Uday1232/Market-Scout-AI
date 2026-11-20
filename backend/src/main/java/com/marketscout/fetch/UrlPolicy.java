package com.marketscout.fetch;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public class UrlPolicy {

    private static final int MAX_URL_LENGTH = 2048;
    private static final Pattern IPV4_DOTTED_OR_INT = Pattern.compile("^(\\d{1,3}\\.){1,3}\\d{1,3}$|^\\d+$");
    private static final Pattern HEX_OR_OCTAL_IP = Pattern.compile("^0[xX][0-9a-fA-F]+$|^0[0-7]+$");

    public record ValidatedUrl(
        URI uri,
        String normalizedUrl,
        String scheme,
        String host,
        int port
    ) {}

    private final boolean prodProfile;
    private final Set<String> allowedPrivateHosts;

    public UrlPolicy(boolean prodProfile, Set<String> allowedPrivateHosts) {
        this.prodProfile = prodProfile;
        this.allowedPrivateHosts = allowedPrivateHosts != null ? allowedPrivateHosts : Set.of();
    }

    public ValidatedUrl validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new UrlBlockedException("URL must not be blank");
        }

        if (rawUrl.length() > MAX_URL_LENGTH) {
            throw new UrlBlockedException("URL length exceeds 2048 characters");
        }

        if (rawUrl.contains("\\") || rawUrl.toLowerCase(Locale.ROOT).contains("%5c")) {
            throw new UrlBlockedException("URL must not contain backslashes");
        }

        String preNormalized = preNormalizeHostToIdn(rawUrl.trim());

        URI uri;
        try {
            uri = new URI(preNormalized);
        } catch (URISyntaxException e) {
            throw new UrlBlockedException("Malformed URL: " + e.getMessage());
        }

        if (uri.getUserInfo() != null || rawUrl.contains("@")) {
            throw new UrlBlockedException("URL userinfo/credentials not permitted");
        }

        String scheme = uri.getScheme();
        if (scheme == null) {
            throw new UrlBlockedException("URL scheme is missing");
        }
        scheme = scheme.toLowerCase(Locale.ROOT);

        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new UrlBlockedException("Scheme not supported: " + scheme);
        }

        if (prodProfile && !scheme.equals("https")) {
            throw new UrlBlockedException("HTTPS only in production");
        }

        String rawHost = uri.getHost();
        if (rawHost == null || rawHost.isBlank()) {
            throw new UrlBlockedException("URL host is missing");
        }

        int port = uri.getPort();
        if (port == -1) {
            port = scheme.equals("https") ? 443 : 80;
        }

        String hostLower = rawHost.toLowerCase(Locale.ROOT);
        String hostPortKey = hostLower + ":" + port;
        boolean isDevAllowed = allowedPrivateHosts.contains(hostPortKey) || allowedPrivateHosts.contains(hostLower);

        if (!isDevAllowed) {
            if (port != 80 && port != 443) {
                throw new UrlBlockedException("Non-standard port forbidden: " + port);
            }

            if (isIpLiteralOrPrivateHostname(hostLower)) {
                throw new UrlBlockedException("IP-literal or private hostnames forbidden: " + hostLower);
            }
        }

        String normalizedHost;
        try {
            normalizedHost = IDN.toASCII(hostLower).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            throw new UrlBlockedException("Invalid host IDN: " + hostLower);
        }

        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }

        String query = uri.getRawQuery();

        boolean isDefaultPort = (scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443);
        String normalizedUrl = scheme + "://" + normalizedHost + (isDefaultPort ? "" : ":" + port) + path + (query != null ? "?" + query : "");

        URI cleanUri;
        try {
            cleanUri = new URI(normalizedUrl);
        } catch (URISyntaxException e) {
            throw new UrlBlockedException("Normalized URL invalid: " + e.getMessage());
        }

        return new ValidatedUrl(cleanUri, normalizedUrl, scheme, normalizedHost, port);
    }

    private static String preNormalizeHostToIdn(String rawUrl) {
        int schemeEnd = rawUrl.indexOf("://");
        if (schemeEnd == -1) {
            return rawUrl;
        }
        int authStart = schemeEnd + 3;
        int authEnd = rawUrl.length();
        for (int i = authStart; i < rawUrl.length(); i++) {
            char c = rawUrl.charAt(i);
            if (c == '/' || c == '?' || c == '#' || c == '\\') {
                authEnd = i;
                break;
            }
        }
        String auth = rawUrl.substring(authStart, authEnd);
        if (auth.contains("@") || auth.isBlank()) {
            return rawUrl;
        }
        String host = auth;
        String portPart = "";
        int colonIdx = auth.lastIndexOf(':');
        if (colonIdx != -1 && !auth.contains("]")) {
            host = auth.substring(0, colonIdx);
            portPart = auth.substring(colonIdx);
        } else if (auth.startsWith("[") && auth.contains("]:")) {
            int closeBracket = auth.indexOf("]:");
            host = auth.substring(0, closeBracket + 1);
            portPart = auth.substring(closeBracket + 1);
        }
        try {
            String asciiHost = IDN.toASCII(host.toLowerCase(Locale.ROOT));
            return rawUrl.substring(0, authStart) + asciiHost + portPart + rawUrl.substring(authEnd);
        } catch (Exception e) {
            return rawUrl;
        }
    }

    private boolean isIpLiteralOrPrivateHostname(String host) {
        if (host.startsWith("[") && host.endsWith("]")) {
            return true;
        }

        if (IPV4_DOTTED_OR_INT.matcher(host).matches() || HEX_OR_OCTAL_IP.matcher(host).matches()) {
            return true;
        }

        if (host.equals("localhost") || host.endsWith(".localhost") ||
            host.endsWith(".internal") || host.endsWith(".local") ||
            host.endsWith(".onion")) {
            return true;
        }

        // Check if all-digit or mixed dot components with hex/octal
        String[] parts = host.split("\\.");
        if (parts.length >= 2) {
            boolean allNumericOrHex = true;
            for (String part : parts) {
                if (!part.matches("^(\\d+|0[xX][0-9a-fA-F]+)$")) {
                    allNumericOrHex = false;
                    break;
                }
            }
            if (allNumericOrHex) {
                return true;
            }
        }

        return false;
    }
}
