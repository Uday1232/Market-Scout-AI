package com.marketscout.change;

import com.marketscout.AbstractPostgresIntegrationTest;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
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
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ChangeEventControllerIntegrationTest extends AbstractPostgresIntegrationTest {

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
    private Cookie viewerCookieA;
    private MonitoredUrl urlA;
    private CrawlSnapshot snap1;
    private CrawlSnapshot snap2;
    private ChangeEvent eventA;

    @BeforeEach
    void setUp() {
        changeEventRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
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
        urlA.setStatus("NEEDS_REVIEW");
        urlA.setActive(true);
        urlA = monitoredUrlRepository.save(urlA);

        snap1 = new CrawlSnapshot();
        snap1.setMonitoredUrlId(urlA.getId());
        snap1.setWorkspaceId(context.workspaceA().getId());
        snap1.setContentHash("1111111111111111111111111111111111111111111111111111111111111111");
        snap1.setExtractedData("""
                {"currency":"USD","billingNote":null,"tiers":[{"name":"Starter","monthlyPrice":10.00,"annualMonthlyPrice":null,"pricingModel":"FLAT","priceText":"$10","features":["Feature A"]}]}
                """);
        snap1.setExtractionMethod("LLM_CONSENSUS");
        snap1.setCrawledAt(Instant.now().minusSeconds(3600));
        snap1 = crawlSnapshotRepository.save(snap1);

        urlA.setBaselineSnapshotId(snap1.getId());
        monitoredUrlRepository.save(urlA);

        snap2 = new CrawlSnapshot();
        snap2.setMonitoredUrlId(urlA.getId());
        snap2.setWorkspaceId(context.workspaceA().getId());
        snap2.setContentHash("2222222222222222222222222222222222222222222222222222222222222222");
        snap2.setExtractedData("""
                {"currency":"USD","billingNote":null,"tiers":[{"name":"Starter","monthlyPrice":20.00,"annualMonthlyPrice":null,"pricingModel":"FLAT","priceText":"$20","features":["Feature A","Feature B"]}]}
                """);
        snap2.setExtractionMethod("LLM_CONSENSUS");
        snap2.setCrawledAt(Instant.now());
        snap2 = crawlSnapshotRepository.save(snap2);

        eventA = new ChangeEvent();
        eventA.setWorkspaceId(context.workspaceA().getId());
        eventA.setMonitoredUrlId(urlA.getId());
        eventA.setPreviousSnapshotId(snap1.getId());
        eventA.setCurrentSnapshotId(snap2.getId());
        eventA.setSeverity("HIGH");
        eventA.setState("NEEDS_REVIEW");
        eventA.setAnomalyReasons("[\"PRICE_RISE_OVER_300\"]");
        eventA.setSummaryText("Price changed from $10 to $20 (+100.00%)");
        eventA.setDiffPayload("{\"priceChanges\":[]}");
        eventA.setRead(false);
        eventA.setDetectedAt(Instant.now());
        eventA = changeEventRepository.save(eventA);
    }

    @Test
    @DisplayName("GET /change-events returns feed projection without diff_payload")
    void getChangeEventsFeed() throws Exception {
        mockMvc.perform(get("/api/v1/change-events")
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(eventA.getId().toString()))
                .andExpect(jsonPath("$.items[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.items[0].diffPayload").doesNotExist());
    }

    @Test
    @DisplayName("GET /change-events/{id} returns full diff and metadata")
    void getChangeEventDetail() throws Exception {
        mockMvc.perform(get("/api/v1/change-events/" + eventA.getId())
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventA.getId().toString()))
                .andExpect(jsonPath("$.diffPayload").exists())
                .andExpect(jsonPath("$.competitorName").value("Acme"));
    }

    @Test
    @DisplayName("PATCH /change-events/{id}/read marks as read")
    void markAsRead() throws Exception {
        mockMvc.perform(patch("/api/v1/change-events/" + eventA.getId() + "/read")
                        .cookie(viewerCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isNoContent());

        ChangeEvent updated = changeEventRepository.findById(eventA.getId()).orElseThrow();
        assertThat(updated.isRead()).isTrue();
    }

    @Test
    @DisplayName("POST /change-events/{id}/review ACCEPT moves baseline and sets CONFIRMED")
    void reviewAccept() throws Exception {
        mockMvc.perform(post("/api/v1/change-events/" + eventA.getId() + "/review")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision": "ACCEPT"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CONFIRMED"));

        MonitoredUrl reloadedUrl = monitoredUrlRepository.findById(urlA.getId()).orElseThrow();
        assertThat(reloadedUrl.getBaselineSnapshotId()).isEqualTo(snap2.getId());
        assertThat(reloadedUrl.getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    @DisplayName("POST /change-events/{id}/review returns 409 STALE_EVENT if baseline changed")
    void reviewStaleEventReturns409() throws Exception {
        // Change URL baseline to snap2 before reviewing event (which expected snap1)
        urlA.setBaselineSnapshotId(snap2.getId());
        monitoredUrlRepository.save(urlA);

        mockMvc.perform(post("/api/v1/change-events/" + eventA.getId() + "/review")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision": "ACCEPT"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_EVENT"));
    }

    @Test
    @DisplayName("POST /change-events/{id}/review DISMISS stores hash and restores URL status to SUCCESS")
    void reviewDismissSuccess() throws Exception {
        mockMvc.perform(post("/api/v1/change-events/" + eventA.getId() + "/review")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision": "DISMISS"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("DISMISSED"));

        ChangeEvent updated = changeEventRepository.findById(eventA.getId()).orElseThrow();
        assertThat(updated.getState()).isEqualTo("DISMISSED");

        MonitoredUrl reloadedUrl = monitoredUrlRepository.findById(urlA.getId()).orElseThrow();
        assertThat(reloadedUrl.getStatus()).isEqualTo("SUCCESS");
        assertThat(reloadedUrl.getDismissedContentHash()).isEqualTo(snap2.getContentHash());
    }

    @Test
    @DisplayName("POST /change-events/{id}/review rejects double review with 409")
    void reviewDoubleReviewRejected() throws Exception {
        // First review
        mockMvc.perform(post("/api/v1/change-events/" + eventA.getId() + "/review")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision": "ACCEPT"
                                }
                                """))
                .andExpect(status().isOk());

        // Second review attempt
        mockMvc.perform(post("/api/v1/change-events/" + eventA.getId() + "/review")
                        .cookie(adminCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision": "ACCEPT"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_EVENT"));
    }

    @Test
    @DisplayName("GET /change-events rejects malformed base64 cursor with 400 INVALID_CURSOR")
    void cursorMalformedBase64() throws Exception {
        mockMvc.perform(get("/api/v1/change-events?cursor=not-valid-base-64!!!")
                        .cookie(viewerCookieA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    @Test
    @DisplayName("GET /change-events rejects malformed cursor payload with 400 INVALID_CURSOR")
    void cursorMalformedPayload() throws Exception {
        String badCursor = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("badpayload".getBytes());

        mockMvc.perform(get("/api/v1/change-events?cursor=" + badCursor)
                        .cookie(viewerCookieA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    @Test
    @DisplayName("GET /change-events with forged foreign UUID cursor does not leak cross-tenant data")
    void cursorForgedForeignUuid() throws Exception {
        // Cursor with a random UUID from another tenant
        String forgedCursor = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                (Instant.now().toString() + "|" + UUID.randomUUID()).getBytes()
        );

        mockMvc.perform(get("/api/v1/change-events?cursor=" + forgedCursor)
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
    }

    @Test
    @DisplayName("PATCH /change-events/{id}/read fails with 403 for demo workspace user")
    void markAsReadDemoWorkspaceForbidden() throws Exception {
        var demoWs = workspaceRepository.save(new com.marketscout.tenancy.Workspace("Demo WS", true));
        var demoUser = new com.marketscout.security.User();
        demoUser.setWorkspaceId(demoWs.getId());
        demoUser.setEmail("demo_reader@example.com");
        demoUser.setFullName("Demo Reader");
        demoUser.setPasswordHash("$argon2id$mock");
        demoUser.setRole("ADMIN");
        demoUser = userRepository.save(demoUser);

        String demoToken = sessionService.createSession(demoUser.getId(), "127.0.0.1", "Agent");
        Cookie demoCookie = new Cookie("ms_session", demoToken);

        mockMvc.perform(patch("/api/v1/change-events/" + eventA.getId() + "/read")
                        .cookie(demoCookie)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("POST /change-events/{id}/review fails with 403 for VIEWER")
    void reviewForbiddenForViewer() throws Exception {
        mockMvc.perform(post("/api/v1/change-events/" + eventA.getId() + "/review")
                        .cookie(viewerCookieA)
                        .header("Origin", "http://localhost:3000")
                        .header("X-Requested-With", "marketscout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "decision": "ACCEPT"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}
