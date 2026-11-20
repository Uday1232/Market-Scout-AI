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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class StuckJobSweeperIntegrationTest {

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
    private StuckJobSweeper sweeper;

    @Autowired
    private CrawlJobRepository crawlJobRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    private Workspace workspace;
    private MonitoredUrl url;

    @BeforeEach
    void setUp() {
        crawlJobRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = workspaceRepository.save(new Workspace("Test Workspace", false));
        Competitor competitor = competitorRepository.save(new Competitor(workspace.getId(), "Acme Corp", "acme.com"));

        MonitoredUrl mUrl = new MonitoredUrl();
        mUrl.setWorkspaceId(workspace.getId());
        mUrl.setCompetitorId(competitor.getId());
        mUrl.setUrl("https://acme.com/pricing");
        mUrl.setPageType("PRICING");
        mUrl.setScanFrequency("DAILY");
        url = monitoredUrlRepository.save(mUrl);
    }

    @Test
    @DisplayName("Stuck RUNNING job (> 10 min) is recovered to QUEUED when attempts < max_attempts")
    void stuckJobRecoveredToQueued() {
        Instant now = Instant.now();

        CrawlJob stuckJob = new CrawlJob();
        stuckJob.setWorkspaceId(workspace.getId());
        stuckJob.setMonitoredUrlId(url.getId());
        stuckJob.setKind("SCHEDULED");
        stuckJob.setStatus("RUNNING");
        stuckJob.setAttempts(1);
        stuckJob.setMaxAttempts(3);
        stuckJob.setLockedBy("crashed-worker");
        stuckJob.setLockedAt(now.minus(Duration.ofMinutes(15)));
        stuckJob = crawlJobRepository.save(stuckJob);

        int recoveredCount = sweeper.sweep(now, Duration.ofMinutes(10));
        assertThat(recoveredCount).isEqualTo(1);

        CrawlJob updated = crawlJobRepository.findById(stuckJob.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo("QUEUED");
        assertThat(updated.getLockedBy()).isNull();
        assertThat(updated.getLockedAt()).isNull();
    }

    @Test
    @DisplayName("Stuck RUNNING job (> 10 min) is marked FAILED when attempts >= max_attempts")
    void stuckJobFailedWhenAttemptsExhausted() {
        Instant now = Instant.now();

        CrawlJob exhaustedJob = new CrawlJob();
        exhaustedJob.setWorkspaceId(workspace.getId());
        exhaustedJob.setMonitoredUrlId(url.getId());
        exhaustedJob.setKind("SCHEDULED");
        exhaustedJob.setStatus("RUNNING");
        exhaustedJob.setAttempts(3);
        exhaustedJob.setMaxAttempts(3);
        exhaustedJob.setLockedBy("crashed-worker");
        exhaustedJob.setLockedAt(now.minus(Duration.ofMinutes(15)));
        exhaustedJob = crawlJobRepository.save(exhaustedJob);

        int sweptCount = sweeper.sweep(now, Duration.ofMinutes(10));
        assertThat(sweptCount).isEqualTo(1);

        CrawlJob updated = crawlJobRepository.findById(exhaustedJob.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo("FAILED");
        assertThat(updated.getLastErrorCode()).isEqualTo("JOB_TIMEOUT_EXHAUSTED");
        assertThat(updated.getFinishedAt()).isNotNull();
    }
}
