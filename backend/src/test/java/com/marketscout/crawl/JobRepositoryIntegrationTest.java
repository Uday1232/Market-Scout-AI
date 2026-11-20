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
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class JobRepositoryIntegrationTest {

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
    private JobRepository jobRepository;

    @Autowired
    private CrawlJobRepository crawlJobRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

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
    @DisplayName("20 queued jobs and 4 concurrent workers: each job claimed exactly once via FOR UPDATE SKIP LOCKED")
    void twentyJobsFourWorkersClaimedExactlyOnce() throws Exception {
        int jobCount = 20;
        int workerCount = 4;

        List<MonitoredUrl> urls = new ArrayList<>();
        for (int i = 0; i < jobCount; i++) {
            MonitoredUrl url = new MonitoredUrl();
            url.setWorkspaceId(workspace.getId());
            url.setCompetitorId(competitor.getId());
            url.setUrl("https://acme.com/pricing-" + i);
            url.setPageType("PRICING");
            url.setScanFrequency("DAILY");
            urls.add(monitoredUrlRepository.save(url));
        }

        Instant now = Instant.now();
        for (MonitoredUrl url : urls) {
            CrawlJob job = new CrawlJob();
            job.setWorkspaceId(workspace.getId());
            job.setMonitoredUrlId(url.getId());
            job.setKind("SCHEDULED");
            job.setStatus("QUEUED");
            job.setRunAt(now.minusSeconds(10));
            jobRepository.save(job);
        }

        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        Set<UUID> claimedJobIds = ConcurrentHashMap.newKeySet();
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(workerCount);

        for (int w = 0; w < workerCount; w++) {
            final String workerInstanceId = "worker-" + w;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    while (true) {
                        Optional<CrawlJob> claimed = jobRepository.claimNextJob(workerInstanceId, Instant.now());
                        if (claimed.isEmpty()) {
                            break;
                        }
                        CrawlJob job = claimed.get();
                        assertThat(claimedJobIds.add(job.getId()))
                            .as("Job %s was claimed more than once!", job.getId())
                            .isTrue();
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean completed = doneLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(completed).isTrue();
        assertThat(claimedJobIds).hasSize(jobCount);

        List<CrawlJob> remainingQueued = crawlJobRepository.findAll().stream()
            .filter(j -> "QUEUED".equals(j.getStatus()))
            .toList();
        assertThat(remainingQueued).isEmpty();

        List<CrawlJob> runningJobs = crawlJobRepository.findAll().stream()
            .filter(j -> "RUNNING".equals(j.getStatus()))
            .toList();
        assertThat(runningJobs).hasSize(jobCount);
        for (CrawlJob rj : runningJobs) {
            assertThat(rj.getAttempts()).isEqualTo(1);
            assertThat(rj.getLockedBy()).startsWith("worker-");
            assertThat(rj.getLockedAt()).isNotNull();
        }
    }
}
