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

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class DueUrlSchedulerIntegrationTest {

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
    private DueUrlScheduler scheduler;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private CrawlJobRepository crawlJobRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    private Workspace workspace;
    private Competitor competitor;

    @BeforeEach
    void setUp() {
        crawlJobRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = workspaceRepository.save(new Workspace("Test Workspace", false));
        competitor = competitorRepository.save(new Competitor(workspace.getId(), "Acme Corp", "acme.com"));
    }

    @Test
    @DisplayName("Due active URLs are scheduled; ON_DEMAND URLs are never scheduled")
    void dueUrlsAreScheduled() {
        Instant now = Instant.now();

        // 1. Due DAILY url
        MonitoredUrl dailyUrl = new MonitoredUrl();
        dailyUrl.setWorkspaceId(workspace.getId());
        dailyUrl.setCompetitorId(competitor.getId());
        dailyUrl.setUrl("https://acme.com/daily");
        dailyUrl.setPageType("PRICING");
        dailyUrl.setScanFrequency("DAILY");
        dailyUrl.setActive(true);
        dailyUrl.setNextScanAt(now.minusSeconds(10));
        dailyUrl = monitoredUrlRepository.save(dailyUrl);

        // 2. Due WEEKLY url
        MonitoredUrl weeklyUrl = new MonitoredUrl();
        weeklyUrl.setWorkspaceId(workspace.getId());
        weeklyUrl.setCompetitorId(competitor.getId());
        weeklyUrl.setUrl("https://acme.com/weekly");
        weeklyUrl.setPageType("PRICING");
        weeklyUrl.setScanFrequency("WEEKLY");
        weeklyUrl.setActive(true);
        weeklyUrl.setNextScanAt(now.minusSeconds(10));
        weeklyUrl = monitoredUrlRepository.save(weeklyUrl);

        // 3. ON_DEMAND url (should never be scheduled)
        MonitoredUrl onDemandUrl = new MonitoredUrl();
        onDemandUrl.setWorkspaceId(workspace.getId());
        onDemandUrl.setCompetitorId(competitor.getId());
        onDemandUrl.setUrl("https://acme.com/on-demand");
        onDemandUrl.setPageType("PRICING");
        onDemandUrl.setScanFrequency("ON_DEMAND");
        onDemandUrl.setActive(true);
        onDemandUrl.setNextScanAt(now.minusSeconds(10));
        onDemandUrl = monitoredUrlRepository.save(onDemandUrl);

        int scheduled = scheduler.scheduleDueUrls(now);
        assertThat(scheduled).isEqualTo(2);

        List<CrawlJob> jobs = crawlJobRepository.findAll();
        assertThat(jobs).hasSize(2);
        assertThat(jobs).extracting(CrawlJob::getMonitoredUrlId)
            .containsExactlyInAnyOrder(dailyUrl.getId(), weeklyUrl.getId())
            .doesNotContain(onDemandUrl.getId());

        // Check next_scan_at advanced
        MonitoredUrl updatedDaily = monitoredUrlRepository.findById(dailyUrl.getId()).orElseThrow();
        assertThat(updatedDaily.getNextScanAt()).isAfterOrEqualTo(now.plus(Duration.ofHours(23)));

        MonitoredUrl updatedWeekly = monitoredUrlRepository.findById(weeklyUrl.getId()).orElseThrow();
        assertThat(updatedWeekly.getNextScanAt()).isAfterOrEqualTo(now.plus(Duration.ofDays(6)));
    }

    @Test
    @DisplayName("Dual scheduler firing creates only one job per URL (ON CONFLICT DO NOTHING)")
    void dualSchedulerDeduplication() {
        Instant now = Instant.now();

        MonitoredUrl dailyUrl = new MonitoredUrl();
        dailyUrl.setWorkspaceId(workspace.getId());
        dailyUrl.setCompetitorId(competitor.getId());
        dailyUrl.setUrl("https://acme.com/daily-test");
        dailyUrl.setPageType("PRICING");
        dailyUrl.setScanFrequency("DAILY");
        dailyUrl.setActive(true);
        dailyUrl.setNextScanAt(now.minusSeconds(10));
        dailyUrl = monitoredUrlRepository.save(dailyUrl);

        // Simulate two scheduler executions firing concurrently or sequentially before worker runs
        int firstRun = scheduler.scheduleDueUrls(now);
        assertThat(firstRun).isEqualTo(1);

        // Reset nextScanAt to past to test conflict
        dailyUrl.setNextScanAt(now.minusSeconds(10));
        monitoredUrlRepository.save(dailyUrl);

        int secondRun = scheduler.scheduleDueUrls(now);

        List<CrawlJob> jobs = crawlJobRepository.findAll();
        assertThat(jobs).hasSize(1);
    }
}
