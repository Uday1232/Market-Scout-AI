package com.marketscout.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class SessionCookieHelperTest {

    @Test
    @DisplayName("Uses __Host- prefix and Secure=true when SESSION_COOKIE_SECURE=true")
    void usesHostPrefixWhenSecure() {
        SessionCookieHelper helper = new SessionCookieHelper(true);
        ResponseCookie cookie = helper.createSessionCookie("token-123", Duration.ofHours(12));
        assertThat(cookie.getName()).isEqualTo("__Host-ms_session");
        assertThat(cookie.getValue()).isEqualTo("token-123");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.getDomain()).isNull();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
    }

    @Test
    @DisplayName("Uses ms_session and Secure=false when SESSION_COOKIE_SECURE=false for local dev")
    void usesLocalDevCookieWhenInsecure() {
        SessionCookieHelper helper = new SessionCookieHelper(false);
        ResponseCookie cookie = helper.createSessionCookie("token-123", Duration.ofHours(12));
        assertThat(cookie.getName()).isEqualTo("ms_session");
        assertThat(cookie.getValue()).isEqualTo("token-123");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.isSecure()).isFalse();
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.getDomain()).isNull();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
    }

    @Test
    @DisplayName("Creates logout cookie with Max-Age 0")
    void createsLogoutCookieWithMaxAgeZero() {
        SessionCookieHelper helper = new SessionCookieHelper(true);
        ResponseCookie cookie = helper.createLogoutCookie();
        assertThat(cookie.getName()).isEqualTo("__Host-ms_session");
        assertThat(cookie.getValue()).isEmpty();
        assertThat(cookie.getMaxAge().getSeconds()).isZero();
    }
}
