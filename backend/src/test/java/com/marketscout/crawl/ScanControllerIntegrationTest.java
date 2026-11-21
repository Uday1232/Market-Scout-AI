package com.marketscout.crawl;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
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
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ScanControllerIntegrationTest extends AbstractPostgresIntegrationTest {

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
    private CrawlJobRepository crawlJobRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private SessionRepository sessionRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private TenantIsolationTestSupport.TenantContext context;
    private Cookie adminCookieA;
    private Cookie viewerCookieA;
    private MonitoredUrl urlA;

    @BeforeEach
    void setUp() {
        crawlJobRepository.deleteAll();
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

        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));
        urlA = new MonitoredUrl();
        urlA.setCompetitorId(comp.getId());
        urlA.setWorkspaceId(context.workspaceA().getId());
        urlA.setUrl("https://acme.com/pricing");
        urlA.setPageType("PRICING");
        urlA.setScanFrequency("DAILY");
        urlA.setStatus("PENDING");
        urlA.setActive(true);
        urlA = monitoredUrlRepository.save(urlA);
    }

    @Test
    @DisplayName("POST /urls/{id}/scan enqueues job and returns 202 for ADMIN")
    void scanUrlSuccess() throws Exception {
        mockMvc.perform(post("/api/v1/urls/" + urlA.getId() + "/scan")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobId").isNotEmpty())
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }

    @Test
    @DisplayName("POST /urls/{id}/scan within 60s cooldown returns 429 with Retry-After: 60")
    void scanUrlCooldown429() throws Exception {
        urlA.setLastCrawledAt(Instant.now().minusSeconds(10));
        monitoredUrlRepository.save(urlA);

        mockMvc.perform(post("/api/v1/urls/" + urlA.getId() + "/scan")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.code").value("SCAN_COOLDOWN"));
    }

    @Test
    @DisplayName("GET /jobs/{id} returns job status and URL status")
    void getJobStatusSuccess() throws Exception {
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlA.getId());
        job.setWorkspaceId(context.workspaceA().getId());
        job.setKind("MANUAL");
        job.setStatus("QUEUED");
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setRunAt(Instant.now());
        job = crawlJobRepository.save(job);

        mockMvc.perform(get("/api/v1/jobs/" + job.getId())
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value(job.getId().toString()))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.urlStatus").value("PENDING"));
    }

    @Test
    @DisplayName("POST /urls/{id}/scan exceeds daily scan limit returns 429 with Retry-After: 86400")
    void scanUrlDailyLimitExceeded() throws Exception {
        // Pre-fill usage_daily to reach the workspace limit of 50
        jdbcTemplate.update("INSERT INTO usage_daily (workspace_id, day, scans, llm_calls, prompt_tokens, completion_tokens) VALUES (?, CURRENT_DATE, 50, 0, 0, 0)",
                context.workspaceA().getId());

        mockMvc.perform(post("/api/v1/urls/" + urlA.getId() + "/scan")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "86400"))
                .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("POST /urls/{id}/scan returns existing active job idempotently")
    void scanUrlReturnsExistingActiveJob() throws Exception {
        CrawlJob activeJob = new CrawlJob();
        activeJob.setMonitoredUrlId(urlA.getId());
        activeJob.setWorkspaceId(context.workspaceA().getId());
        activeJob.setKind("MANUAL");
        activeJob.setStatus("RUNNING");
        activeJob.setAttempts(1);
        activeJob.setMaxAttempts(3);
        activeJob.setRunAt(Instant.now());
        activeJob = crawlJobRepository.save(activeJob);

        mockMvc.perform(post("/api/v1/urls/" + urlA.getId() + "/scan")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobId").value(activeJob.getId().toString()))
                .andExpect(jsonPath("$.status").value("RUNNING"));
    }

    @Test
    @DisplayName("POST /urls/{id}/scan fails with 403 for VIEWER")
    void scanUrlForbiddenForViewer() throws Exception {
        mockMvc.perform(post("/api/v1/urls/" + urlA.getId() + "/scan")
                        .cookie(viewerCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("POST /urls/{id}/scan fails with 403 for demo workspace")
    void scanUrlForbiddenForDemoWorkspace() throws Exception {
        var demoWs = workspaceRepository.save(new com.marketscout.tenancy.Workspace("Demo WS", true));
        var demoUser = new com.marketscout.security.User();
        demoUser.setWorkspaceId(demoWs.getId());
        demoUser.setEmail("demo_scan@example.com");
        demoUser.setFullName("Demo Scan User");
        demoUser.setPasswordHash("$argon2id$mock");
        demoUser.setRole("ADMIN");
        demoUser = userRepository.save(demoUser);

        String demoToken = sessionService.createSession(demoUser.getId(), "127.0.0.1", "Agent");
        Cookie demoCookie = new Cookie("ms_session", demoToken);

        mockMvc.perform(post("/api/v1/urls/" + urlA.getId() + "/scan")
                        .cookie(demoCookie)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
