package com.marketscout.security;

import com.marketscout.common.audit.AuditLogger;
import com.marketscout.common.error.FeatureDisabledException;
import com.marketscout.security.SecurityBeansConfig.DummyHashProvider;
import com.marketscout.security.dto.*;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final SessionService sessionService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final LoginRateLimiter loginRateLimiter;
    private final AuditLogger auditLogger;
    private final DummyHashProvider dummyHashProvider;
    private final Clock clock;

    private final boolean registrationEnabled;
    private final boolean demoEnabled;

    public record LoginResult(String rawToken, UserResponse userResponse) {}

    public AuthService(UserRepository userRepository,
                       WorkspaceRepository workspaceRepository,
                       SessionService sessionService,
                       PasswordEncoder passwordEncoder,
                       PasswordPolicy passwordPolicy,
                       LoginRateLimiter loginRateLimiter,
                       AuditLogger auditLogger,
                       DummyHashProvider dummyHashProvider,
                       Clock clock,
                       @Value("${app.auth.registration-enabled:false}") boolean registrationEnabled,
                       @Value("${app.auth.demo-enabled:true}") boolean demoEnabled) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.sessionService = sessionService;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.loginRateLimiter = loginRateLimiter;
        this.auditLogger = auditLogger;
        this.dummyHashProvider = dummyHashProvider;
        this.clock = clock;
        this.registrationEnabled = registrationEnabled;
        this.demoEnabled = demoEnabled;
    }

    @Transactional(noRollbackFor = {InvalidCredentialsException.class, AccountLockedException.class})
    public LoginResult login(LoginRequest request, String ip, String userAgent) {
        String email = request.email() != null ? request.email().trim() : "";
        loginRateLimiter.checkLoginRateLimit(ip, email);

        Optional<User> optionalUser = userRepository.findByEmailIgnoreCase(email);
        if (optionalUser.isEmpty()) {
            passwordEncoder.matches(request.password() != null ? request.password() : "", dummyHashProvider.dummyHash());
            auditLogger.log(null, null, "LOGIN_FAILURE", "USER", null, ip, Map.of("email", email, "reason", "USER_NOT_FOUND"));
            throw new InvalidCredentialsException("Invalid email or password.");
        }

        User user = optionalUser.get();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(clock.instant())) {
            auditLogger.log(user.getWorkspaceId(), user.getId(), "LOGIN_FAILURE", "USER", user.getId().toString(), ip, Map.of("reason", "ACCOUNT_LOCKED"));
            throw new AccountLockedException("Account is temporarily locked due to consecutive failed logins. Please try again later.");
        }

        boolean matches = passwordEncoder.matches(request.password() != null ? request.password() : "", user.getPasswordHash());
        if (!matches) {
            int failed = user.getFailedLogins() + 1;
            user.setFailedLogins(failed);
            if (failed >= 5) {
                user.setLockedUntil(clock.instant().plus(Duration.ofMinutes(15)));
            }
            userRepository.save(user);
            auditLogger.log(user.getWorkspaceId(), user.getId(), "LOGIN_FAILURE", "USER", user.getId().toString(), ip, Map.of("reason", "INVALID_PASSWORD"));
            throw new InvalidCredentialsException("Invalid email or password.");
        }

        user.setFailedLogins(0);
        user.setLockedUntil(null);
        userRepository.save(user);

        String rawToken = sessionService.createSession(user.getId(), ip, userAgent);
        auditLogger.log(user.getWorkspaceId(), user.getId(), "LOGIN_SUCCESS", "USER", user.getId().toString(), ip, Map.of());

        UserResponse response = new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole(), user.getWorkspaceId());
        return new LoginResult(rawToken, response);
    }

    @Transactional
    public void logout(String rawToken, AuthenticatedUser caller, String ip) {
        if (rawToken != null && !rawToken.isBlank()) {
            sessionService.revokeSession(rawToken);
        }
        if (caller != null) {
            auditLogger.log(caller.workspaceId(), caller.userId(), "LOGOUT", "SESSION", null, ip, Map.of());
        }
    }

    @Transactional(readOnly = true)
    public AuthMeResponse getMe(AuthenticatedUser user) {
        User userEntity = userRepository.findById(user.userId())
                .orElseThrow(() -> new InvalidCredentialsException("User not found."));
        return new AuthMeResponse(
                userEntity.getId(),
                userEntity.getEmail(),
                userEntity.getFullName(),
                userEntity.getRole(),
                userEntity.getWorkspaceId(),
                user.demoWorkspace()
        );
    }

    @Transactional
    public LoginResult register(RegisterRequest request, String ip, String userAgent) {
        if (!registrationEnabled) {
            throw new FeatureDisabledException("Registration is not enabled.");
        }

        String email = request.email() != null ? request.email().trim() : "";
        passwordPolicy.validate(request.password(), email);

        if (userRepository.findByEmailIgnoreCase(email).isPresent()) {
            throw new IllegalArgumentException("Email is already registered.");
        }

        Workspace workspace = new Workspace(request.workspaceName() != null ? request.workspaceName().trim() : "Default Workspace", false);
        workspace = workspaceRepository.save(workspace);

        User user = new User();
        user.setWorkspaceId(workspace.getId());
        user.setEmail(email);
        user.setFullName(request.fullName() != null ? request.fullName().trim() : "Admin User");
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole("ADMIN");
        user = userRepository.save(user);

        String rawToken = sessionService.createSession(user.getId(), ip, userAgent);
        auditLogger.log(workspace.getId(), user.getId(), "USER_REGISTER", "USER", user.getId().toString(), ip, Map.of());

        UserResponse userResponse = new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole(), workspace.getId());
        return new LoginResult(rawToken, userResponse);
    }

    @Transactional
    public LoginResult demoLogin(String ip, String userAgent) {
        if (!demoEnabled) {
            throw new FeatureDisabledException("Demo mode is not enabled.");
        }

        Workspace demoWorkspace = workspaceRepository.findByName("Demo Workspace")
                .orElseGet(() -> workspaceRepository.save(new Workspace("Demo Workspace", true)));

        User demoUser = userRepository.findByEmailIgnoreCase("demo@marketscout.local")
                .orElseGet(() -> {
                    User u = new User();
                    u.setWorkspaceId(demoWorkspace.getId());
                    u.setEmail("demo@marketscout.local");
                    u.setFullName("Demo Viewer");
                    u.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));
                    u.setRole("VIEWER");
                    return userRepository.save(u);
                });

        String rawToken = sessionService.createSession(demoUser.getId(), ip, userAgent);
        auditLogger.log(demoWorkspace.getId(), demoUser.getId(), "DEMO_LOGIN", "USER", demoUser.getId().toString(), ip, Map.of());

        UserResponse userResponse = new UserResponse(demoUser.getId(), demoUser.getEmail(), demoUser.getFullName(), demoUser.getRole(), demoWorkspace.getId());
        return new LoginResult(rawToken, userResponse);
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request, String currentRawToken, String ip) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("User not found."));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Current password is not correct.");
        }

        passwordPolicy.validate(request.newPassword(), user.getEmail());

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        if (currentRawToken != null && !currentRawToken.isBlank()) {
            sessionService.revokeOtherSessions(userId, currentRawToken);
        }

        auditLogger.log(user.getWorkspaceId(), user.getId(), "PASSWORD_CHANGE", "USER", user.getId().toString(), ip, Map.of());
    }
}
