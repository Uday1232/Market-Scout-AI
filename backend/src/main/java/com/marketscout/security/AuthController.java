package com.marketscout.security;

import com.marketscout.common.audit.ClientIpResolver;
import com.marketscout.security.AuthService.LoginResult;
import com.marketscout.security.dto.*;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final SessionCookieHelper cookieHelper;
    private final ClientIpResolver clientIpResolver;

    public AuthController(AuthService authService,
                          SessionCookieHelper cookieHelper,
                          ClientIpResolver clientIpResolver) {
        this.authService = authService;
        this.cookieHelper = cookieHelper;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/login")
    public ResponseEntity<UserResponse> login(@RequestBody LoginRequest request,
                                              HttpServletRequest httpRequest,
                                              HttpServletResponse httpResponse) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);

        LoginResult result = authService.login(request, ip, userAgent);
        ResponseCookie cookie = cookieHelper.createSessionCookie(result.rawToken(), Duration.ofHours(12));
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(result.userResponse());
    }

    @PostMapping("/logout")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AuthenticatedUser user,
                                       HttpServletRequest httpRequest,
                                       HttpServletResponse httpResponse) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        String rawToken = extractToken(httpRequest);

        authService.logout(rawToken, user, ip);
        ResponseCookie cookie = cookieHelper.createLogoutCookie();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<AuthMeResponse> me(@AuthenticationPrincipal AuthenticatedUser user) {
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(authService.getMe(user));
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@RequestBody RegisterRequest request,
                                                 HttpServletRequest httpRequest,
                                                 HttpServletResponse httpResponse) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);

        LoginResult result = authService.register(request, ip, userAgent);
        ResponseCookie cookie = cookieHelper.createSessionCookie(result.rawToken(), Duration.ofHours(12));
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.status(HttpStatus.CREATED).body(result.userResponse());
    }

    @PostMapping("/demo")
    public ResponseEntity<UserResponse> demo(HttpServletRequest httpRequest,
                                             HttpServletResponse httpResponse) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);

        LoginResult result = authService.demoLogin(ip, userAgent);
        ResponseCookie cookie = cookieHelper.createSessionCookie(result.rawToken(), Duration.ofHours(12));
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(result.userResponse());
    }

    @PostMapping("/change-password")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN', 'VIEWER')")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthenticatedUser user,
                                               @RequestBody ChangePasswordRequest request,
                                               HttpServletRequest httpRequest) {
        String ip = clientIpResolver.resolveClientIp(httpRequest);
        String rawToken = extractToken(httpRequest);

        authService.changePassword(user.userId(), request, rawToken, ip);
        return ResponseEntity.noContent().build();
    }

    private String extractToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String expectedName = cookieHelper.getCookieName();
        for (Cookie cookie : cookies) {
            if (expectedName.equals(cookie.getName()) || "ms_session".equals(cookie.getName()) || "__Host-ms_session".equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
