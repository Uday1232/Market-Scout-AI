package com.marketscout.tenancy;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlJob;
import com.marketscout.crawl.CrawlJobRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.security.SessionRepository;
import com.marketscout.security.SessionService;
import com.marketscout.security.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class Phase8TenantIsolationIntegrationTest extends AbstractPostgresIntegrationTest {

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
    private CrawlSnapshotRepository crawlSnapshotRepository;

    @Autowired
    private ChangeEventRepository changeEventRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private SessionRepository sessionRepository;

    private TenantIsolationTestSupport.TenantContext context;
    private Cookie adminCookieA;

    private Competitor compB;
    private MonitoredUrl urlB;
    private CrawlJob jobB;
    private ChangeEvent eventB;

    @BeforeEach
    void setUp() {
        changeEventRepository.deleteAll();
        crawlJobRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        sessionRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        context = tenantSupport.setupTwoWorkspaces();
        String tokenAdminA = sessionService.createSession(context.adminA().getId(), "127.0.0.1", "Agent");
        adminCookieA = new Cookie("ms_session", tokenAdminA);

        // Populate Workspace B resources
        compB = competitorRepository.save(new Competitor(context.workspaceB().getId(), "Beta Corp", "betacorp.com"));

        urlB = new MonitoredUrl();
        urlB.setCompetitorId(compB.getId());
        urlB.setWorkspaceId(context.workspaceB().getId());
        urlB.setUrl("https://betacorp.com/pricing");
        urlB.setPageType("PRICING");
        urlB.setScanFrequency("DAILY");
        urlB.setStatus("SUCCESS");
        urlB.setActive(true);
        urlB = monitoredUrlRepository.save(urlB);

        jobB = new CrawlJob();
        jobB.setMonitoredUrlId(urlB.getId());
        jobB.setWorkspaceId(context.workspaceB().getId());
        jobB.setKind("MANUAL");
        jobB.setStatus("QUEUED");
        jobB.setRunAt(Instant.now());
        jobB = crawlJobRepository.save(jobB);

        CrawlSnapshot snapB = new CrawlSnapshot();
        snapB.setMonitoredUrlId(urlB.getId());
        snapB.setWorkspaceId(context.workspaceB().getId());
        snapB.setContentHash("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        snapB.setExtractedData("{}");
        snapB.setExtractionMethod("LLM_CONSENSUS");
        snapB.setCrawledAt(Instant.now());
        snapB = crawlSnapshotRepository.save(snapB);

        eventB = new ChangeEvent();
        eventB.setWorkspaceId(context.workspaceB().getId());
        eventB.setMonitoredUrlId(urlB.getId());
        eventB.setCurrentSnapshotId(snapB.getId());
        eventB.setSeverity("HIGH");
        eventB.setState("NEEDS_REVIEW");
        eventB.setAnomalyReasons("[]");
        eventB.setSummaryText("Summary");
        eventB.setDiffPayload("{}");
        eventB.setRead(false);
        eventB.setDetectedAt(Instant.now());
        eventB = changeEventRepository.save(eventB);
    }

    @Test
    @DisplayName("Tenant Isolation: Workspace A deleting Workspace B competitor returns 404")
    void crossWorkspaceCompetitorDeleteReturns404() throws Exception {
        mockMvc.perform(delete("/api/v1/competitors/" + compB.getId())
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Tenant Isolation: Workspace A adding URL to Workspace B competitor returns 404")
    void crossWorkspaceUrlCreateReturns404() throws Exception {
        mockMvc.perform(post("/api/v1/competitors/" + compB.getId() + "/urls")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://betacorp.com/pricing",
                                  "scanFrequency": "DAILY"
                                }
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Tenant Isolation: Workspace A scanning Workspace B URL returns 404")
    void crossWorkspaceScanUrlReturns404() throws Exception {
        mockMvc.perform(post("/api/v1/urls/" + urlB.getId() + "/scan")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Tenant Isolation: Workspace A accessing Workspace B job returns 404")
    void crossWorkspaceGetJobReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/jobs/" + jobB.getId())
                        .cookie(adminCookieA))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Tenant Isolation: Workspace A accessing Workspace B change event returns 404")
    void crossWorkspaceGetChangeEventReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/change-events/" + eventB.getId())
                        .cookie(adminCookieA))
                .andExpect(status().isNotFound());
    }
}
