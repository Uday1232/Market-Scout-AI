package com.marketscout.security;

import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SessionAuthenticationFilterTest {

    private SessionService sessionService;
    private UserRepository userRepository;
    private WorkspaceRepository workspaceRepository;
    private SessionCookieHelper cookieHelper;
    private SessionAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        sessionService = mock(SessionService.class);
        userRepository = mock(UserRepository.class);
        workspaceRepository = mock(WorkspaceRepository.class);
        cookieHelper = new SessionCookieHelper(false);
        filter = new SessionAuthenticationFilter(sessionService, userRepository, workspaceRepository, cookieHelper);
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Sets AuthenticatedUser in SecurityContext when valid session cookie present")
    void populatesAuthenticationWhenValidSession() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();

        Session session = new Session();
        session.setUserId(userId);

        User user = new User();
        user.setId(userId);
        user.setWorkspaceId(workspaceId);
        user.setRole("ADMIN");

        Workspace workspace = new Workspace("Acme", false);
        workspace.setId(workspaceId);

        when(sessionService.validateSession("valid-raw-token")).thenReturn(Optional.of(session));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(workspaceRepository.findById(workspaceId)).thenReturn(Optional.of(workspace));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.setCookies(new Cookie("ms_session", "valid-raw-token"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal())
                .isInstanceOf(AuthenticatedUser.class);

        AuthenticatedUser principal = (AuthenticatedUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertThat(principal.userId()).isEqualTo(userId);
        assertThat(principal.workspaceId()).isEqualTo(workspaceId);
        assertThat(principal.role()).isEqualTo("ADMIN");
        assertThat(principal.demoWorkspace()).isFalse();
    }

    @Test
    @DisplayName("Leaves SecurityContext empty when session cookie is missing")
    void anonymousWhenCookieMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Leaves SecurityContext empty when session token is invalid or expired")
    void anonymousWhenSessionInvalid() throws Exception {
        when(sessionService.validateSession("invalid-token")).thenReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        request.setCookies(new Cookie("ms_session", "invalid-token"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
