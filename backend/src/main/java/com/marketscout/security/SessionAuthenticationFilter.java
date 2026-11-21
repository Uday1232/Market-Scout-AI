package com.marketscout.security;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private final SessionService sessionService;
    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final SessionCookieHelper cookieHelper;

    public SessionAuthenticationFilter(SessionService sessionService,
                                       UserRepository userRepository,
                                       WorkspaceRepository workspaceRepository,
                                       SessionCookieHelper cookieHelper) {
        this.sessionService = sessionService;
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.cookieHelper = cookieHelper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String rawToken = extractTokenFromCookie(request);

        if (rawToken != null && !rawToken.isBlank()) {
            Optional<Session> optionalSession = sessionService.validateSession(rawToken);
            if (optionalSession.isPresent()) {
                Session session = optionalSession.get();
                Optional<User> optionalUser = userRepository.findById(session.getUserId());
                if (optionalUser.isPresent()) {
                    User user = optionalUser.get();
                    Optional<Workspace> optionalWorkspace = workspaceRepository.findById(user.getWorkspaceId());
                    boolean isDemo = optionalWorkspace.map(Workspace::isDemo).orElse(false);

                    AuthenticatedUser principal = new AuthenticatedUser(
                            user.getId(),
                            user.getWorkspaceId(),
                            user.getRole(),
                            isDemo
                    );

                    PreAuthenticatedAuthenticationToken authentication = new PreAuthenticatedAuthenticationToken(
                            principal,
                            rawToken,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole()))
                    );

                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            }
        }

        filterChain.doFilter(request, response);
    }

    private String extractTokenFromCookie(HttpServletRequest request) {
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
