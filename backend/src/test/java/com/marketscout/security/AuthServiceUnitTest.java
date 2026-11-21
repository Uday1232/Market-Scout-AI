package com.marketscout.security;

import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.error.FeatureDisabledException;
import com.marketscout.security.SecurityBeansConfig.DummyHashProvider;
import com.marketscout.security.dto.ChangePasswordRequest;
import com.marketscout.security.dto.LoginRequest;
import com.marketscout.security.dto.RegisterRequest;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceUnitTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private SessionService sessionService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private PasswordPolicy passwordPolicy;

    @Mock
    private LoginRateLimiter loginRateLimiter;

    @Mock
    private AuditLogger auditLogger;

    @Mock
    private DummyHashProvider dummyHashProvider;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-21T10:00:00Z"), ZoneOffset.UTC);

    private AuthService authServiceWithRegistration;
    private AuthService authServiceWithoutRegistration;
    private AuthService authServiceDemoDisabled;

    @BeforeEach
    void setUp() {
        authServiceWithRegistration = new AuthService(
                userRepository, workspaceRepository, sessionService, passwordEncoder,
                passwordPolicy, loginRateLimiter, auditLogger, dummyHashProvider, clock,
                true, true
        );
        authServiceWithoutRegistration = new AuthService(
                userRepository, workspaceRepository, sessionService, passwordEncoder,
                passwordPolicy, loginRateLimiter, auditLogger, dummyHashProvider, clock,
                false, true
        );
        authServiceDemoDisabled = new AuthService(
                userRepository, workspaceRepository, sessionService, passwordEncoder,
                passwordPolicy, loginRateLimiter, auditLogger, dummyHashProvider, clock,
                false, false
        );
    }

    @Test
    @DisplayName("register succeeds when registration is enabled")
    void registerSuccess() {
        RegisterRequest req = new RegisterRequest("Acme Corp", "admin@acme.corp", "Password12345!", "Acme Admin");

        when(userRepository.findByEmailIgnoreCase("admin@acme.corp")).thenReturn(Optional.empty());
        Workspace ws = new Workspace("Acme Corp", false);
        ws.setId(UUID.randomUUID());
        when(workspaceRepository.save(any(Workspace.class))).thenReturn(ws);

        User savedUser = new User();
        savedUser.setId(UUID.randomUUID());
        savedUser.setEmail("admin@acme.corp");
        savedUser.setFullName("Acme Admin");
        savedUser.setRole("ADMIN");
        savedUser.setWorkspaceId(ws.getId());
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        when(passwordEncoder.encode(req.password())).thenReturn("hashed-pwd");
        when(sessionService.createSession(eq(savedUser.getId()), any(), any())).thenReturn("raw-token-123");

        AuthService.LoginResult result = authServiceWithRegistration.register(req, "127.0.0.1", "Agent");

        assertThat(result.rawToken()).isEqualTo("raw-token-123");
        assertThat(result.userResponse().email()).isEqualTo("admin@acme.corp");
        verify(passwordPolicy).validate("Password12345!", "admin@acme.corp");
    }

    @Test
    @DisplayName("register throws FeatureDisabledException when registration is disabled")
    void registerThrowsWhenDisabled() {
        RegisterRequest req = new RegisterRequest("Acme Corp", "admin@acme.corp", "Password12345!", "Acme Admin");

        assertThatThrownBy(() -> authServiceWithoutRegistration.register(req, "127.0.0.1", "Agent"))
                .isInstanceOf(FeatureDisabledException.class)
                .hasMessageContaining("Registration is not enabled");
    }

    @Test
    @DisplayName("register throws IllegalArgumentException when email already registered")
    void registerThrowsWhenEmailDuplicate() {
        RegisterRequest req = new RegisterRequest("Acme Corp", "admin@acme.corp", "Password12345!", "Acme Admin");
        when(userRepository.findByEmailIgnoreCase("admin@acme.corp")).thenReturn(Optional.of(new User()));

        assertThatThrownBy(() -> authServiceWithRegistration.register(req, "127.0.0.1", "Agent"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Email is already registered");
    }

    @Test
    @DisplayName("demoLogin throws FeatureDisabledException when demo is disabled")
    void demoLoginThrowsWhenDisabled() {
        assertThatThrownBy(() -> authServiceDemoDisabled.demoLogin("127.0.0.1", "Agent"))
                .isInstanceOf(FeatureDisabledException.class)
                .hasMessageContaining("Demo mode is not enabled");
    }

    @Test
    @DisplayName("login throws AccountLockedException when account is currently locked")
    void loginThrowsWhenAccountLocked() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("locked@example.com");
        user.setWorkspaceId(UUID.randomUUID());
        user.setLockedUntil(clock.instant().plusSeconds(300)); // 5 mins in future

        when(userRepository.findByEmailIgnoreCase("locked@example.com")).thenReturn(Optional.of(user));

        LoginRequest req = new LoginRequest("locked@example.com", "Password123!");

        assertThatThrownBy(() -> authServiceWithRegistration.login(req, "127.0.0.1", "Agent"))
                .isInstanceOf(AccountLockedException.class)
                .hasMessageContaining("Account is temporarily locked");
    }

    @Test
    @DisplayName("changePassword throws InvalidCredentialsException on wrong current password")
    void changePasswordThrowsOnWrongCurrentPassword() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setEmail("user@example.com");
        user.setPasswordHash("hashed-old");

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("WrongPassword123!", "hashed-old")).thenReturn(false);

        ChangePasswordRequest req = new ChangePasswordRequest("WrongPassword123!", "NewPassword123!");

        assertThatThrownBy(() -> authServiceWithRegistration.changePassword(userId, req, "token-1", "127.0.0.1"))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessageContaining("Current password is not correct");
    }

    @Test
    @DisplayName("changePassword updates password hash and revokes other sessions")
    void changePasswordSuccess() {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setEmail("user@example.com");
        user.setPasswordHash("hashed-old");

        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("OldPassword123!", "hashed-old")).thenReturn(true);
        when(passwordEncoder.encode("NewPassword123!")).thenReturn("hashed-new");

        ChangePasswordRequest req = new ChangePasswordRequest("OldPassword123!", "NewPassword123!");

        authServiceWithRegistration.changePassword(userId, req, "active-raw-token", "127.0.0.1");

        assertThat(user.getPasswordHash()).isEqualTo("hashed-new");
        verify(userRepository).save(user);
        verify(sessionService).revokeOtherSessions(userId, "active-raw-token");
    }
}
