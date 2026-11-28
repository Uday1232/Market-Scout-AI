package com.marketscout.common.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

@Component
public class ClientIpResolver {

    private final List<IpAddressMatcher> trustedProxyMatchers;

    public ClientIpResolver(@Value("${app.security.trusted-proxies:172.28.0.0/24,127.0.0.1,::1,0:0:0:0:0:0:0:1}") String trustedProxiesStr) {
        this.trustedProxyMatchers = Arrays.stream(trustedProxiesStr.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(IpAddressMatcher::new)
                .toList();
    }

    public String resolveClientIp(HttpServletRequest request) {
        String directIp = request.getRemoteAddr();
        if (directIp == null) {
            return "unknown";
        }

        boolean isTrusted = trustedProxyMatchers.stream().anyMatch(matcher -> matcher.matches(directIp.trim()));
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
