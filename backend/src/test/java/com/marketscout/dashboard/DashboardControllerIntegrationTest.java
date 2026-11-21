package com.marketscout.dashboard;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class DashboardControllerIntegrationTest extends AbstractPostgresIntegrationTest {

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
    private PricePointRepository pricePointRepository;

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
    private Cookie viewerCookieA;

    @BeforeEach
    void setUp() {
        changeEventRepository.deleteAll();
        pricePointRepository.deleteAll();
        crawlJobRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        sessionRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();

        context = tenantSupport.setupTwoWorkspaces();
        String tokenViewerA = sessionService.createSession(context.viewerA().getId(), "127.0.0.1", "Agent");
        viewerCookieA = new Cookie("ms_session", tokenViewerA);

        Competitor comp = competitorRepository.save(new Competitor(context.workspaceA().getId(), "Acme", "acme.com"));
        MonitoredUrl url = new MonitoredUrl();
        url.setCompetitorId(comp.getId());
        url.setWorkspaceId(context.workspaceA().getId());
        url.setUrl("https://acme.com/pricing");
        url.setPageType("PRICING");
        url.setScanFrequency("DAILY");
        url.setStatus("SUCCESS");
        url.setActive(true);
        url = monitoredUrlRepository.save(url);

        CrawlSnapshot snap = new CrawlSnapshot();
        snap.setMonitoredUrlId(url.getId());
        snap.setWorkspaceId(context.workspaceA().getId());
        snap.setContentHash("1111111111111111111111111111111111111111111111111111111111111111");
        snap.setExtractedData("{}");
        snap.setExtractionMethod("LLM_CONSENSUS");
        snap.setCrawledAt(Instant.now());
        snap = crawlSnapshotRepository.save(snap);

        url.setBaselineSnapshotId(snap.getId());
        monitoredUrlRepository.save(url);

        PricePoint pp1 = new PricePoint();
        pp1.setSnapshotId(snap.getId());
        pp1.setMonitoredUrlId(url.getId());
        pp1.setWorkspaceId(context.workspaceA().getId());
        pp1.setTierKey("starter");
        pp1.setTierName("Starter");
        pp1.setTierRank((short) 1);
        pp1.setMonthlyPrice(BigDecimal.valueOf(19.00));
        pp1.setCurrency("USD");
        pp1.setPricingModel("FLAT");
        pp1.setRecordedAt(Instant.now());
        pricePointRepository.save(pp1);

        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(url.getId());
        job.setWorkspaceId(context.workspaceA().getId());
        job.setKind("SCHEDULED");
        job.setStatus("DONE");
        job.setRunAt(Instant.now());
        crawlJobRepository.save(job);
    }

    @Test
    @DisplayName("GET /dashboard/summary returns KPI counts in one aggregate response")
    void getDashboardSummarySuccess() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/summary")
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monitoredUrls").value(1))
                .andExpect(jsonPath("$.competitors").value(1))
                .andExpect(jsonPath("$.crawlsThisMonth").isNumber());
    }

    @Test
    @DisplayName("GET /dashboard/pricing-matrix returns latest baseline per competitor")
    void getPricingMatrixSuccess() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/pricing-matrix")
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.competitors[0].competitorName").value("Acme"))
                .andExpect(jsonPath("$.competitors[0].tiers[0].tierName").value("Starter"))
                .andExpect(jsonPath("$.competitors[0].tiers[0].monthlyPrice").value(19.0));
    }

    @Test
    @DisplayName("GET /dashboard/price-trends returns step series per competitor")
    void getPriceTrendsSuccess() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/price-trends?rank=ENTRY&months=6")
                        .cookie(viewerCookieA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").value("ENTRY"))
                .andExpect(jsonPath("$.series[0].competitorName").value("Acme"))
                .andExpect(jsonPath("$.series[0].points[0].price").value(19.0));
    }
}
