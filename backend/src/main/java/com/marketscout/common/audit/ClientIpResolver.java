package com.marketscout.common.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

@Component
public class ClientIpResolver {

    private final List<String> trustedProxies;

    public ClientIpResolver(@Value("${app.security.trusted-proxies:127.0.0.1,::1,0:0:0:0:0:0:0:1}") String trustedProxiesStr) {
        this.trustedProxies = Arrays.stream(trustedProxiesStr.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public String resolveClientIp(HttpServletRequest request) {
        String directIp = request.getRemoteAddr();
        if (directIp == null) {
            return "unknown";
        }

        boolean isTrusted = trustedProxies.contains(directIp.trim());
        if (!isTrusted) {
            return directIp.trim();
        }

        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            String[] tokens = xForwardedFor.split(",");
            if (tokens.length > 0 && !tokens[0].trim().isEmpty()) {
                return tokens[0].trim();
            }
        }

        return directIp.trim();
    }
}
