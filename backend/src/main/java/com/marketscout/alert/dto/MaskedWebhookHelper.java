package com.marketscout.alert.dto;

public class MaskedWebhookHelper {

    public static String mask(String host, String rawUrl) {
        if (host == null || host.isBlank()) {
            return "****";
        }
        if (rawUrl == null || rawUrl.isBlank()) {
            return host + "/****";
        }
        String last4 = rawUrl.length() >= 4 ? rawUrl.substring(rawUrl.length() - 4) : rawUrl;
        return host + "/..." + last4;
    }
}
