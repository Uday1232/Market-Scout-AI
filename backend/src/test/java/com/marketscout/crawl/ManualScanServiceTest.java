package com.marketscout.crawl;

import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class ManualScanServiceTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("marketscout_test")
        .withUsername("marketscout")
        .withPassword("marketscout");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private ManualScanService manualScanService;

    @Autowired
    private CrawlJobRepository crawlJobRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private UsageDailyRepository usageDailyRepository;

    private Workspace workspace;
    private MonitoredUrl url;

    @BeforeEach
    void setUp() {
        crawlJobRepository.deleteAll();
        usageDailyRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = new Workspace("Test Workspace", false);
        workspace.setDailyScanLimit(5);
        workspace = workspaceRepository.save(workspace);

        Competitor competitor = competitorRepository.save(new Competitor(workspace.getId(), "Acme Corp", "acme.com"));

        MonitoredUrl mUrl = new MonitoredUrl();
        mUrl.setWorkspaceId(workspace.getId());
        mUrl.setCompetitorId(competitor.getId());
        mUrl.setUrl("https://acme.com/manual");
        mUrl.setPageType("PRICING");
        mUrl.setScanFrequency("ON_DEMAND");
        url = monitoredUrlRepository.save(mUrl);
    }

    @Test
    @DisplayName("Manual scan enqueues new job when cooldown and limits are satisfied")
    void manualScanEnqueuesJob() {
        CrawlJob job = manualScanService.triggerScan(url.getId(), workspace.getId(), null);

        assertThat(job).isNotNull();
        assertThat(job.getKind()).isEqualTo("MANUAL");
        assertThat(job.getStatus()).isEqualTo("QUEUED");
        assertThat(job.getMonitoredUrlId()).isEqualTo(url.getId());
    }

    @Test
    @DisplayName("Repeated manual scan returns existing active job without error (idempotent)")
    void repeatedScanReturnsExistingJob() {
        CrawlJob job1 = manualScanService.triggerScan(url.getId(), workspace.getId(), null);
        CrawlJob job2 = manualScanService.triggerScan(url.getId(), workspace.getId(), null);

        assertThat(job1.getId()).isEqualTo(job2.getId());
        assertThat(crawlJobRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("60-second cooldown is enforced if URL was recently crawled")
    void cooldownEnforcedIfRecentlyCrawled() {
        url.setLastCrawledAt(Instant.now().minusSeconds(30)); // 30s ago < 60s
        monitoredUrlRepository.save(url);

        assertThatThrownBy(() -> manualScanService.triggerScan(url.getId(), workspace.getId(), null))
            .isInstanceOf(ScanCooldownException.class)
            .hasMessageContaining("cooldown");
    }

    @Test
    @DisplayName("Daily scan limit exhaustion triggers BudgetExceededException")
    void dailyLimitExhaustion() {
        // Workspace limit is 5
        // Exhaust budget
        for (int i = 0; i < 5; i++) {
            MonitoredUrl u = new MonitoredUrl();
            u.setWorkspaceId(workspace.getId());
            u.setCompetitorId(url.getCompetitorId());
            u.setUrl("https://acme.com/url-" + i);
            u.setPageType("PRICING");
            u.setScanFrequency("ON_DEMAND");
            u = monitoredUrlRepository.save(u);
            manualScanService.triggerScan(u.getId(), workspace.getId(), null);
        }

        MonitoredUrl sixthUrl = new MonitoredUrl();
        sixthUrl.setWorkspaceId(workspace.getId());
        sixthUrl.setCompetitorId(url.getCompetitorId());
        sixthUrl.setUrl("https://acme.com/url-6");
        sixthUrl.setPageType("PRICING");
        sixthUrl.setScanFrequency("ON_DEMAND");
        sixthUrl = monitoredUrlRepository.save(sixthUrl);

        final UUID sixthId = sixthUrl.getId();
        assertThatThrownBy(() -> manualScanService.triggerScan(sixthId, workspace.getId(), null))
            .isInstanceOf(BudgetExceededException.class)
            .hasMessageContaining("limit");
    }
}
