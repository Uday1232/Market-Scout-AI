package com.marketscout.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class SessionCookieHelper {

    private final boolean cookieSecure;
    private final String cookieName;

    public SessionCookieHelper(@Value("${app.session.cookie-secure:false}") boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
        this.cookieName = cookieSecure ? "__Host-ms_session" : "ms_session";
    }

    public ResponseCookie createSessionCookie(String rawToken, Duration maxAge) {
        return ResponseCookie.from(cookieName, rawToken)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .maxAge(maxAge)
                .sameSite("Lax")
                .build();
    }

    public ResponseCookie createLogoutCookie() {
        return ResponseCookie.from(cookieName, "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .maxAge(0)
                .sameSite("Lax")
                .build();
    }

    public String getCookieName() {
        return cookieName;
    }
}
