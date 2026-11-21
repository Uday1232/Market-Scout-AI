package com.marketscout.competitor;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.fetch.ValidatingDnsResolver;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.UserRepository;
import com.marketscout.tenancy.TenantIsolationTestSupport;
import com.marketscout.tenancy.WorkspaceRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.net.InetAddress;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CompetitorControllerIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private TenantIsolationTestSupport tenantSupport;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private SessionRepository sessionRepository;

    @MockitoBean
    private ValidatingDnsResolver validatingDnsResolver;

    private TenantIsolationTestSupport.TenantContext context;
    private Cookie adminCookieA;
    private Cookie viewerCookieA;

    @BeforeEach
    void setUp() throws Exception {
        when(validatingDnsResolver.resolve(anyString()))
                .thenReturn(new InetAddress[]{InetAddress.getByName("93.184.216.34")});

        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        sessionRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        context = tenantSupport.setupTwoWorkspaces();
        String tokenAdminA = sessionService.createSession(context.adminA().getId(), "127.0.0.1", "Agent");
        adminCookieA = new Cookie("ms_session", tokenAdminA);

        String tokenViewerA = sessionService.createSession(context.viewerA().getId(), "127.0.0.1", "Agent");
        viewerCookieA = new Cookie("ms_session", tokenViewerA);
    }

    @Test
    @DisplayName("POST /competitors creates competitor for ADMIN")
    void createCompetitorSuccess() throws Exception {
        mockMvc.perform(post("/api/v1/competitors")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme SaaS",
                                  "domain": "acme.com"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.name").value("Acme SaaS"))
                .andExpect(jsonPath("$.domain").value("acme.com"));
    }

    @Test
    @DisplayName("POST /competitors fails for VIEWER with 403")
    void createCompetitorViewerForbidden() throws Exception {
        mockMvc.perform(post("/api/v1/competitors")
                        .cookie(viewerCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme SaaS",
                                  "domain": "acme.com"
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /competitors/{id} deletes competitor and cascades for ADMIN")
    void deleteCompetitorSuccess() throws Exception {
        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "To Delete", "todelete.com"));

        mockMvc.perform(delete("/api/v1/competitors/" + comp.getId())
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNoContent());

        assertThat(competitorRepository.findById(comp.getId())).isEmpty();
    }

    @Test
    @DisplayName("POST /competitors/{id}/urls rejects SSRF vectors with 422 URL_BLOCKED")
    void createUrlSsrfBlocked() throws Exception {
        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Local Corp", "localhost"));

        mockMvc.perform(post("/api/v1/competitors/" + comp.getId() + "/urls")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "http://169.254.169.254/latest/meta-data",
                                  "scanFrequency": "DAILY"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("URL_BLOCKED"));
    }

    @Test
    @DisplayName("POST /competitors/{id}/urls rejects domain mismatch with 422")
    void createUrlDomainMismatch() throws Exception {
        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));

        mockMvc.perform(post("/api/v1/competitors/" + comp.getId() + "/urls")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://evil-competitor.com/pricing",
                                  "scanFrequency": "DAILY"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("URL_BLOCKED"));
    }

    @Test
    @DisplayName("GET /competitors returns competitors with URLs in one list")
    void getCompetitorsWithUrls() throws Exception {
        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(context.workspaceA().getId());
        url.setUrl("https://acme.com/pricing");
        url.setPageType("PRICING");
        url.setScanFrequency("DAILY");
        url.setStatus("PENDING");
        url.setActive(true);
        monitoredUrlRepository.save(url);

        mockMvc.perform(get("/api/v1/competitors")
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Acme"))
                .andExpect(jsonPath("$[0].urls[0].url").value("https://acme.com/pricing"));
    }

    @Test
    @DisplayName("POST /competitors enforces 10 competitor limit per workspace (422 LIMIT_EXCEEDED)")
    void competitorLimitEnforced() throws Exception {
        // Create 10 competitors directly
        for (int i = 0; i < 10; i++) {
            competitorRepository.save(new Competitor(context.workspaceA().getId(), "Comp " + i, "comp" + i + ".com"));
        }

        mockMvc.perform(post("/api/v1/competitors")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Comp 11",
                                  "domain": "comp11.com"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("POST /competitors rejects duplicate domain within same workspace (400)")
    void duplicateCompetitorDomainRejected() throws Exception {
        competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));

        mockMvc.perform(post("/api/v1/competitors")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Acme Duplicate",
                                  "domain": "acme.com"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("POST /competitors/{id}/urls enforces 20 URLs limit per workspace (422 LIMIT_EXCEEDED)")
    void urlLimitEnforced() throws Exception {
        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));

        for (int i = 0; i < 20; i++) {
            MonitoredUrl u = new MonitoredUrl();
            u.setCompetitorId(comp.getId());
            u.setWorkspaceId(context.workspaceA().getId());
            u.setUrl("https://acme.com/pricing" + i);
            u.setPageType("PRICING");
            u.setScanFrequency("DAILY");
            u.setStatus("SUCCESS");
            u.setActive(true);
            monitoredUrlRepository.save(u);
        }

        mockMvc.perform(post("/api/v1/competitors/" + comp.getId() + "/urls")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://acme.com/pricing-extra",
                                  "scanFrequency": "DAILY"
                                }
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("POST /competitors/{id}/urls rejects duplicate URL for same competitor (400)")
    void duplicateUrlRejected() throws Exception {
        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));
        MonitoredUrl u = new MonitoredUrl();
        u.setCompetitorId(comp.getId());
        u.setWorkspaceId(context.workspaceA().getId());
        u.setUrl("https://acme.com/pricing");
        u.setPageType("PRICING");
        u.setScanFrequency("DAILY");
        u.setStatus("SUCCESS");
        u.setActive(true);
        monitoredUrlRepository.save(u);

        mockMvc.perform(post("/api/v1/competitors/" + comp.getId() + "/urls")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://acme.com/pricing",
                                  "scanFrequency": "DAILY"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("Mutating competitor endpoints reject demo workspace users with 403")
    void demoWorkspaceWritesForbidden() throws Exception {
        var demoWs = workspaceRepository.save(new com.marketscout.tenancy.Workspace("Demo WS", true));
        var demoUser = new com.marketscout.security.User();
        demoUser.setWorkspaceId(demoWs.getId());
        demoUser.setEmail("demo_admin@example.com");
        demoUser.setFullName("Demo Admin");
        demoUser.setPasswordHash("$argon2id$mock");
        demoUser.setRole("ADMIN");
        demoUser = userRepository.save(demoUser);

        String demoToken = sessionService.createSession(demoUser.getId(), "127.0.0.1", "Agent");
        Cookie demoCookie = new Cookie("ms_session", demoToken);

        mockMvc.perform(post("/api/v1/competitors")
                        .cookie(demoCookie)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Demo Comp",
                                  "domain": "democomp.com"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
