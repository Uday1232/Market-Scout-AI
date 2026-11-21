package com.marketscout.security;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.security.dto.ChangePasswordRequest;
import com.marketscout.security.dto.LoginRequest;
import com.marketscout.security.dto.RegisterRequest;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private SessionRepository sessionRepository;

    private Workspace workspace;
    private User testUser;
    private final String password = "ValidPassword123!";

    @BeforeEach
    void setUp() {
        sessionRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = new Workspace("Test Workspace - " + UUID.randomUUID(), false);
        workspace = workspaceRepository.save(workspace);

        testUser = new User();
        testUser.setWorkspaceId(workspace.getId());
        testUser.setEmail("alice_" + UUID.randomUUID() + "@example.com");
        testUser.setFullName("Alice Smith");
        testUser.setPasswordHash(passwordEncoder.encode(password));
        testUser.setRole("ADMIN");
        testUser = userRepository.save(testUser);
    }

    @Test
    @DisplayName("POST /auth/login returns 200, sets session cookie, and resets failed logins on valid credentials")
    void loginSuccess() throws Exception {
        LoginRequest request = new LoginRequest(testUser.getEmail(), password);

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(header().exists("Set-Cookie"))
                .andExpect(jsonPath("$.email").value(testUser.getEmail()))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        // Rule S4: No hashes or secrets ever in response!
        assertThat(responseBody).doesNotContain("$argon2id$");

        Cookie sessionCookie = result.getResponse().getCookie("ms_session");
        if (sessionCookie == null) {
            sessionCookie = result.getResponse().getCookie("__Host-ms_session");
        }
        assertThat(sessionCookie).isNotNull();
        assertThat(sessionCookie.isHttpOnly()).isTrue();
        assertThat(sessionCookie.getPath()).isEqualTo("/");

        User reloaded = userRepository.findById(testUser.getId()).orElseThrow();
        assertThat(reloaded.getFailedLogins()).isZero();
    }

    @Test
    @DisplayName("POST /auth/login returns 401 on wrong password and increments failed logins")
    void loginWrongPasswordIncrementsFailedLogins() throws Exception {
        LoginRequest request = new LoginRequest(testUser.getEmail(), "WrongPassword123!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password."));

        User reloaded = userRepository.findById(testUser.getId()).orElseThrow();
        assertThat(reloaded.getFailedLogins()).isEqualTo(1);
    }

    @Test
    @DisplayName("User enumeration defense: unknown email returns identical generic 401 error")
    void loginUnknownEmailUserEnumerationDefense() throws Exception {
        LoginRequest request = new LoginRequest("nonexistent@example.com", "SomePassword123!");

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password."));
    }

    @Test
    @DisplayName("Account lockout: 5 consecutive failed logins locks account for 15 minutes")
    void accountLockoutAfter5Failures() throws Exception {
        LoginRequest wrongRequest = new LoginRequest(testUser.getEmail(), "WrongPassword123!");

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("Origin", "http://localhost:3000")
                            .header("X-Requested-With", "marketscout")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(wrongRequest)))
                    .andExpect(status().isUnauthorized());
        }

        User reloaded = userRepository.findById(testUser.getId()).orElseThrow();
        assertThat(reloaded.getFailedLogins()).isEqualTo(5);
        assertThat(reloaded.getLockedUntil()).isNotNull();

        // 6th attempt from another IP (proving account lockout across IPs) returns 401 Account Locked
        LoginRequest correctRequest = new LoginRequest(testUser.getEmail(), password);
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.99"); return req; })
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(correctRequest)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    @DisplayName("Session fixation defense: every login issues a brand new session token")
    void sessionFixationDefenseIssuesNewToken() throws Exception {
        LoginRequest request = new LoginRequest(testUser.getEmail(), password);

        MvcResult firstLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();

        String token1 = extractCookieValue(firstLogin);

        MvcResult secondLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();

        String token2 = extractCookieValue(secondLogin);

        assertThat(token1).isNotBlank();
        assertThat(token2).isNotBlank();
        assertThat(token1).isNotEqualTo(token2);
    }

    @Test
    @DisplayName("POST /auth/logout revokes session in DB and clears cookie")
    void logoutRevokesSessionAndClearsCookie() throws Exception {
        String token = sessionService.createSession(testUser.getId(), "127.0.0.1", "TestAgent");

        MvcResult result = mockMvc.perform(post("/api/v1/auth/logout")
                        .cookie(new Cookie("ms_session", token))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNoContent())
                .andExpect(header().exists("Set-Cookie"))
                .andReturn();

        Cookie clearedCookie = result.getResponse().getCookie("ms_session");
        if (clearedCookie == null) {
            clearedCookie = result.getResponse().getCookie("__Host-ms_session");
        }
        assertThat(clearedCookie).isNotNull();
        assertThat(clearedCookie.getMaxAge()).isZero();

        // Validating old token now returns empty
        assertThat(sessionService.validateSession(token)).isEmpty();
    }

    @Test
    @DisplayName("GET /auth/me returns current user info when authenticated")
    void meReturnsCurrentUserInfo() throws Exception {
        String token = sessionService.createSession(testUser.getId(), "127.0.0.1", "TestAgent");

        mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie("ms_session", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(testUser.getId().toString()))
                .andExpect(jsonPath("$.email").value(testUser.getEmail()))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.workspaceId").value(workspace.getId().toString()))
                .andExpect(jsonPath("$.isDemo").value(false));
    }

    @Test
    @DisplayName("POST /auth/change-password changes hash and revokes all other sessions")
    void changePasswordRevokesOtherSessions() throws Exception {
        String token1 = sessionService.createSession(testUser.getId(), "127.0.0.1", "Session 1");
        String token2 = sessionService.createSession(testUser.getId(), "127.0.0.1", "Session 2");

        String newPassword = "NewSecretPassword123!";
        ChangePasswordRequest request = new ChangePasswordRequest(password, newPassword);

        mockMvc.perform(post("/api/v1/auth/change-password")
                        .cookie(new Cookie("ms_session", token1))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNoContent());

        // token1 is still valid
        assertThat(sessionService.validateSession(token1)).isPresent();
        // token2 has been revoked!
        assertThat(sessionService.validateSession(token2)).isEmpty();

        // New password matches in DB
        User updated = userRepository.findById(testUser.getId()).orElseThrow();
        assertThat(passwordEncoder.matches(newPassword, updated.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("POST /auth/register returns 404 when REGISTRATION_ENABLED=false")
    void registerReturns404WhenDisabled() throws Exception {
        RegisterRequest request = new RegisterRequest("New Workspace", "new@example.com", "Password12345!", "New User");

        mockMvc.perform(post("/api/v1/auth/register")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("POST /auth/demo creates and returns demo session when DEMO_ENABLED=true")
    void demoLoginSuccess() throws Exception {
        mockMvc.perform(post("/api/v1/auth/demo")
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isOk())
                .andExpect(header().exists("Set-Cookie"))
                .andExpect(jsonPath("$.email").value("demo@marketscout.local"))
                .andExpect(jsonPath("$.role").value("VIEWER"));
    }

    private String extractCookieValue(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie("ms_session");
        if (cookie == null) {
            cookie = result.getResponse().getCookie("__Host-ms_session");
        }
        return cookie != null ? cookie.getValue() : null;
    }
}
