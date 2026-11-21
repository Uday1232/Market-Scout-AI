package com.marketscout.demo;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.User;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.TenantIsolationTestSupport;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class DemoSecurityMatrixTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private TenantIsolationTestSupport tenantIsolationSupport;

    private Workspace demoWorkspace;
    private User demoViewer;
    private String demoSessionToken;

    private TenantIsolationTestSupport.TenantContext regularContext;
    private String regularAdminToken;

    private Competitor demoCompetitor;
    private MonitoredUrl demoUrl;

    @BeforeEach
    void setUp() {
        demoWorkspace = workspaceRepository.save(new Workspace("Demo Workspace - " + UUID.randomUUID(), true));

        demoViewer = new User();
        demoViewer.setWorkspaceId(demoWorkspace.getId());
        demoViewer.setEmail("demo_" + UUID.randomUUID() + "@marketscout.local");
        demoViewer.setFullName("Demo Viewer");
        demoViewer.setPasswordHash("$argon2id$mock");
        demoViewer.setRole("VIEWER");
        demoViewer = userRepository.save(demoViewer);

        demoSessionToken = sessionService.createSession(demoViewer.getId(), "127.0.0.1", "TestAgent");

        demoCompetitor = competitorRepository.save(new Competitor(demoWorkspace.getId(), "Acme Demo", "acme-demo-" + UUID.randomUUID() + ".com"));
        demoUrl = new MonitoredUrl();
        demoUrl.setCompetitorId(demoCompetitor.getId());
        demoUrl.setWorkspaceId(demoWorkspace.getId());
        demoUrl.setUrl("https://" + demoCompetitor.getDomain() + "/pricing");
        demoUrl.setScanFrequency("DAILY");
        demoUrl.setStatus("SUCCESS");
        demoUrl = monitoredUrlRepository.save(demoUrl);

        regularContext = tenantIsolationSupport.setupTwoWorkspaces();
        regularAdminToken = sessionService.createSession(regularContext.adminA().getId(), "127.0.0.1", "TestAgent");
    }

    @Test
    @DisplayName("Demo VIEWER user is blocked with 403 on all mutating endpoints")
    void demoViewerCannotCallMutatingEndpoints() throws Exception {
        // 1. POST /competitors -> 403
        mockMvc.perform(post("/api/v1/competitors")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Blocked Corp\",\"domain\":\"blocked.com\"}"))
                .andExpect(status().isForbidden());

        // 2. DELETE /competitors/{id} -> 403
        mockMvc.perform(delete("/api/v1/competitors/" + demoCompetitor.getId())
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isForbidden());

        // 3. POST /competitors/{id}/urls -> 403
        mockMvc.perform(post("/api/v1/competitors/" + demoCompetitor.getId() + "/urls")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://" + demoCompetitor.getDomain() + "/plans\",\"scanFrequency\":\"DAILY\"}"))
                .andExpect(status().isForbidden());

        // 4. POST /urls/{id}/scan -> 403
        mockMvc.perform(post("/api/v1/urls/" + demoUrl.getId() + "/scan")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isForbidden());

        // 5. POST /alert-channels -> 403
        mockMvc.perform(post("/api/v1/alert-channels")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SLACK\",\"label\":\"Team\",\"webhookUrl\":\"https://hooks.slack.com/services/T00/B00/X00\",\"minSeverity\":\"HIGH\"}"))
                .andExpect(status().isForbidden());

        // 6. POST /members -> 403
        mockMvc.perform(post("/api/v1/members")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"newviewer@marketscout.local\",\"fullName\":\"New Member\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Non-demo user calling POST /demo/scenario/{step} receives 403 Forbidden")
    void nonDemoUserCannotCallScenario() throws Exception {
        mockMvc.perform(post("/api/v1/demo/scenario/price-drop")
                        .cookie(new Cookie("ms_session", regularAdminToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("Unauthenticated request to POST /demo/scenario/{step} receives 401 Unauthorized")
    void unauthenticatedCannotCallScenario() throws Exception {
        mockMvc.perform(post("/api/v1/demo/scenario/price-drop")
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Invalid scenario step receives 400 Bad Request")
    void invalidStepReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/demo/scenario/unknown-step")
                        .cookie(new Cookie("ms_session", demoSessionToken))
                        .header("X-Requested-With", "marketscout")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}
