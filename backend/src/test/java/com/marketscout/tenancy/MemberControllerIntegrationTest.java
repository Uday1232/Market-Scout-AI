package com.marketscout.tenancy;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.security.SessionService;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.dto.CreateMemberRequest;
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
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MemberControllerIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Workspace workspace;
    private Workspace demoWorkspace;
    private User adminUser;
    private User viewerUser;
    private User demoAdminUser;

    private String adminToken;
    private String viewerToken;
    private String demoAdminToken;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = workspaceRepository.save(new Workspace("Org A", false));
        demoWorkspace = workspaceRepository.save(new Workspace("Demo Org", true));

        adminUser = new User();
        adminUser.setWorkspaceId(workspace.getId());
        adminUser.setEmail("admin_" + UUID.randomUUID() + "@example.com");
        adminUser.setFullName("Admin A");
        adminUser.setPasswordHash(passwordEncoder.encode("Password12345!"));
        adminUser.setRole("ADMIN");
        adminUser = userRepository.save(adminUser);

        viewerUser = new User();
        viewerUser.setWorkspaceId(workspace.getId());
        viewerUser.setEmail("viewer_" + UUID.randomUUID() + "@example.com");
        viewerUser.setFullName("Viewer A");
        viewerUser.setPasswordHash(passwordEncoder.encode("Password12345!"));
        viewerUser.setRole("VIEWER");
        viewerUser = userRepository.save(viewerUser);

        demoAdminUser = new User();
        demoAdminUser.setWorkspaceId(demoWorkspace.getId());
        demoAdminUser.setEmail("demoadmin_" + UUID.randomUUID() + "@example.com");
        demoAdminUser.setFullName("Demo Admin");
        demoAdminUser.setPasswordHash(passwordEncoder.encode("Password12345!"));
        demoAdminUser.setRole("ADMIN");
        demoAdminUser = userRepository.save(demoAdminUser);

        adminToken = sessionService.createSession(adminUser.getId(), "127.0.0.1", "TestAgent");
        viewerToken = sessionService.createSession(viewerUser.getId(), "127.0.0.1", "TestAgent");
        demoAdminToken = sessionService.createSession(demoAdminUser.getId(), "127.0.0.1", "TestAgent");
    }

    @Test
    @DisplayName("GET /members returns 401 when unauthenticated")
    void membersUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/members"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /members returns list of members for ADMIN, but 403 Forbidden for VIEWER")
    void getMembersRbac() throws Exception {
        mockMvc.perform(get("/api/v1/members")
                        .cookie(new Cookie("ms_session", adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/members")
                        .cookie(new Cookie("ms_session", viewerToken)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /members allows ADMIN to create VIEWER and returns one-time password")
    void createMemberSuccess() throws Exception {
        CreateMemberRequest request = new CreateMemberRequest("newbie_" + UUID.randomUUID() + "@example.com", "New Member");

        mockMvc.perform(post("/api/v1/members")
                        .cookie(new Cookie("ms_session", adminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(request.email()))
                .andExpect(jsonPath("$.role").value("VIEWER"))
                .andExpect(jsonPath("$.oneTimePassword").isNotEmpty());
    }

    @Test
    @DisplayName("POST /members returns 403 Forbidden for VIEWER")
    void createMemberForbiddenForViewer() throws Exception {
        CreateMemberRequest request = new CreateMemberRequest("newbie2@example.com", "New Member");

        mockMvc.perform(post("/api/v1/members")
                        .cookie(new Cookie("ms_session", viewerToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /members returns 403 Forbidden when called in demo workspace (WorkspaceWriteGuard)")
    void createMemberBlockedInDemoWorkspace() throws Exception {
        CreateMemberRequest request = new CreateMemberRequest("demomember@example.com", "Demo Member");

        mockMvc.perform(post("/api/v1/members")
                        .cookie(new Cookie("ms_session", demoAdminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Demo workspace is read-only."));
    }

    @Test
    @DisplayName("DELETE /members/{id} allows ADMIN to delete viewer and revokes sessions")
    void deleteMemberSuccess() throws Exception {
        String viewerSession = sessionService.createSession(viewerUser.getId(), "127.0.0.1", "ViewerAgent");

        mockMvc.perform(delete("/api/v1/members/" + viewerUser.getId())
                        .cookie(new Cookie("ms_session", adminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNoContent());

        assertThat(userRepository.findById(viewerUser.getId())).isEmpty();
        assertThat(sessionService.validateSession(viewerSession)).isEmpty();
    }

    @Test
    @DisplayName("DELETE /members/{id} returns 400 when attempting to delete self")
    void deleteSelfFails() throws Exception {
        mockMvc.perform(delete("/api/v1/members/" + adminUser.getId())
                        .cookie(new Cookie("ms_session", adminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Cannot delete your own account."));
    }

    @Test
    @DisplayName("DELETE /members/{id} returns 400 when attempting to delete the last admin")
    void deleteLastAdminFails() throws Exception {
        // Create second admin
        User admin2 = new User();
        admin2.setWorkspaceId(workspace.getId());
        admin2.setEmail("admin2_" + UUID.randomUUID() + "@example.com");
        admin2.setFullName("Admin 2");
        admin2.setPasswordHash(passwordEncoder.encode("Password12345!"));
        admin2.setRole("ADMIN");
        admin2 = userRepository.save(admin2);

        // Delete second admin (should succeed because 2 admins exist)
        mockMvc.perform(delete("/api/v1/members/" + admin2.getId())
                        .cookie(new Cookie("ms_session", adminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNoContent());

        // Now adminUser is the ONLY admin left. Attempting to delete adminUser by another session or themselves fails
        mockMvc.perform(delete("/api/v1/members/" + adminUser.getId())
                        .cookie(new Cookie("ms_session", adminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DELETE /members/{id} returns 403 when called in demo workspace")
    void deleteMemberBlockedInDemoWorkspace() throws Exception {
        mockMvc.perform(delete("/api/v1/members/" + UUID.randomUUID())
                        .cookie(new Cookie("ms_session", demoAdminToken))
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Demo workspace is read-only."));
    }
}
