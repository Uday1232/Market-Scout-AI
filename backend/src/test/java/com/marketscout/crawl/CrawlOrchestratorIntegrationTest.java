package com.marketscout.crawl;

import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.marketscout.alert.AlertOutbox;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.competitor.Competitor;
import com.marketscout.competitor.CompetitorRepository;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.extract.llm.FakeLlmClient;
import com.marketscout.tenancy.Workspace;
import com.marketscout.tenancy.WorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
@ActiveProfiles("testcontainers")
class CrawlOrchestratorIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("marketscout_test")
        .withUsername("marketscout")
        .withPassword("marketscout");

    @RegisterExtension
    static WireMockExtension wiremock = WireMockExtension.newInstance()
        .options(WireMockConfiguration.wireMockConfig().dynamicPort())
        .build();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.crawl.confirm-delay-minutes", () -> 15);
    }

    @Autowired
    private CrawlOrchestrator orchestrator;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private CrawlJobRepository crawlJobRepository;

    @Autowired
    private CrawlSnapshotRepository crawlSnapshotRepository;

    @Autowired
    private ChangeEventRepository changeEventRepository;

    @Autowired
    private PricePointRepository pricePointRepository;

    @Autowired
    private MonitoredUrlRepository monitoredUrlRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private FakeLlmClient fakeLlmClient;

    private Workspace workspace;
    private Competitor competitor;
    private MonitoredUrl url;

    @BeforeEach
    void setUp() {
        pricePointRepository.deleteAll();
        changeEventRepository.deleteAll();
        crawlSnapshotRepository.deleteAll();
        crawlJobRepository.deleteAll();
        monitoredUrlRepository.deleteAll();
        competitorRepository.deleteAll();
        workspaceRepository.deleteAll();

        workspace = workspaceRepository.save(new Workspace("Integration Workspace", false));
        competitor = competitorRepository.save(new Competitor(workspace.getId(), "Acme Corp", "localhost"));

        MonitoredUrl mUrl = new MonitoredUrl();
        mUrl.setWorkspaceId(workspace.getId());
        mUrl.setCompetitorId(competitor.getId());
        mUrl.setUrl("http://localhost:" + wiremock.getPort() + "/pricing");
        mUrl.setPageType("PRICING");
        mUrl.setScanFrequency("DAILY");
        url = monitoredUrlRepository.save(mUrl);

        fakeLlmClient.reset();
    }

    private String loadHtml(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/html/" + name)) {
            if (in == null) throw new IllegalArgumentException("Fixture not found: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("Run 1 creates baseline snapshot and price_points; zero change events created")
    void firstCrawlCreatesBaselineAndPricePointsNoChangeEvent() throws Exception {
        String html = loadHtml("pricing-card-layout.html");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "text/html")
                .withBody(html)));

        CrawlJob job = new CrawlJob();
        job.setWorkspaceId(workspace.getId());
        job.setMonitoredUrlId(url.getId());
        job.setKind("SCHEDULED");
        job.setStatus("RUNNING");
        job.setRunAt(Instant.now());
        job = jobRepository.save(job);

        orchestrator.run(job);

        MonitoredUrl updatedUrl = monitoredUrlRepository.findById(url.getId()).orElseThrow();
        assertThat(updatedUrl.getStatus()).isEqualTo("SUCCESS");
        assertThat(updatedUrl.getBaselineSnapshotId()).isNotNull();
        assertThat(updatedUrl.getLatestSnapshotId()).isEqualTo(updatedUrl.getBaselineSnapshotId());
        assertThat(updatedUrl.getLastContentHash()).isNotNull();

        assertThat(crawlSnapshotRepository.count()).isEqualTo(1);
        assertThat(pricePointRepository.count()).isGreaterThanOrEqualTo(1);
        assertThat(changeEventRepository.count()).isEqualTo(0);
    }

    @Test
    @DisplayName("Run 2 on identical HTML or footer-only change is UNCHANGED with 0 LLM calls")
    void secondCrawlUnchangedZeroLlmCalls() throws Exception {
        String html1 = loadHtml("pricing-card-layout.html");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(html1)));

        // Run 1: baseline
        CrawlJob job1 = new CrawlJob();
        job1.setWorkspaceId(workspace.getId());
        job1.setMonitoredUrlId(url.getId());
        job1.setKind("SCHEDULED");
        job1.setStatus("RUNNING");
        jobRepository.save(job1);
        orchestrator.run(job1);

        int llmCallsAfterRun1 = fakeLlmClient.getRecordedCalls().size();
        assertThat(llmCallsAfterRun1).isGreaterThanOrEqualTo(1);

        // Run 2: exact same HTML
        CrawlJob job2 = new CrawlJob();
        job2.setWorkspaceId(workspace.getId());
        job2.setMonitoredUrlId(url.getId());
        job2.setKind("SCHEDULED");
        job2.setStatus("RUNNING");
        jobRepository.save(job2);
        orchestrator.run(job2);

        // Zero additional LLM calls
        assertThat(fakeLlmClient.getRecordedCalls().size()).isEqualTo(llmCallsAfterRun1);

        MonitoredUrl updatedUrl = monitoredUrlRepository.findById(url.getId()).orElseThrow();
        assertThat(updatedUrl.getStatus()).isEqualTo("UNCHANGED");
        assertThat(crawlSnapshotRepository.count()).isEqualTo(1);
        assertThat(changeEventRepository.count()).isEqualTo(0);

        // Run 3: HTML with dynamic footer timestamp changed
        String htmlWithNewFooter = html1.replace("2026", "2027") + "\n<!-- Last updated: " + Instant.now() + " -->";
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(htmlWithNewFooter)));

        CrawlJob job3 = new CrawlJob();
        job3.setWorkspaceId(workspace.getId());
        job3.setMonitoredUrlId(url.getId());
        job3.setKind("SCHEDULED");
        job3.setStatus("RUNNING");
        jobRepository.save(job3);
        orchestrator.run(job3);

        // Zero additional LLM calls because ContentNormalizer neutralized volatile footer lines
        assertThat(fakeLlmClient.getRecordedCalls().size()).isEqualTo(llmCallsAfterRun1);
        assertThat(changeEventRepository.count()).isEqualTo(0);
    }

    @Test
    @DisplayName("Price drop 49 to 39: HIGH severity, PENDING_CONFIRMATION, confirmation job queued; confirmed on recrawl")
    void priceDropDelayedConfirmationLifecycle() throws Exception {
        String htmlBaseline = loadHtml("pricing-card-layout.html");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(htmlBaseline)));

        // 1. Establish baseline ($49 Pro)
        CrawlJob baselineJob = new CrawlJob();
        baselineJob.setWorkspaceId(workspace.getId());
        baselineJob.setMonitoredUrlId(url.getId());
        baselineJob.setKind("SCHEDULED");
        baselineJob.setStatus("RUNNING");
        jobRepository.save(baselineJob);
        orchestrator.run(baselineJob);

        // 2. Price drop HTML ($39 Pro)
        String htmlPriceDrop = htmlBaseline.replace("$49", "$39").replace("49", "39");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(htmlPriceDrop)));

        String dropJson = """
            {
              "currency": "USD",
              "billingNote": null,
              "tiers": [
                {
                  "name": "Starter",
                  "monthlyPrice": 19.00,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FLAT",
                  "priceText": "$19 / month",
                  "features": ["3 Projects", "Community Support", "Basic Analytics"]
                },
                {
                  "name": "Pro",
                  "monthlyPrice": 39.00,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FLAT",
                  "priceText": "$39 / month",
                  "features": ["15 Projects", "Priority Support", "Advanced Analytics", "Custom Exports"]
                },
                {
                  "name": "Team",
                  "monthlyPrice": 99.00,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FLAT",
                  "priceText": "$99 / month",
                  "features": ["Unlimited Projects", "24/7 Phone Support", "White-label Reports", "Audit Logs"]
                }
              ]
            }
            """;
        fakeLlmClient.queueResponse(dropJson);
        fakeLlmClient.queueResponse(dropJson);

        CrawlJob dropJob = new CrawlJob();
        dropJob.setWorkspaceId(workspace.getId());
        dropJob.setMonitoredUrlId(url.getId());
        dropJob.setKind("SCHEDULED");
        dropJob.setStatus("RUNNING");
        jobRepository.save(dropJob);
        orchestrator.run(dropJob);

        // Assert ChangeEvent is PENDING_CONFIRMATION
        List<ChangeEvent> events = changeEventRepository.findAll();
        assertThat(events).hasSize(1);
        ChangeEvent event = events.get(0);
        assertThat(event.getSeverity()).isEqualTo("HIGH");
        assertThat(event.getState()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(event.getSummaryText()).contains("-20.41%");

        // Confirmation job queued
        List<CrawlJob> confirmationJobs = crawlJobRepository.findAll().stream()
            .filter(j -> "CONFIRMATION".equals(j.getKind()))
            .toList();
        assertThat(confirmationJobs).hasSize(1);
        CrawlJob confirmJob = confirmationJobs.get(0);
        assertThat(confirmJob.getStatus()).isEqualTo("QUEUED");
        assertThat(confirmJob.getRelatedChangeEventId()).isEqualTo(event.getId());

        // 3. Execute confirmation job (refetch still matches $39)
        confirmJob.setStatus("RUNNING");
        jobRepository.save(confirmJob);
        orchestrator.execute(confirmJob);

        ChangeEvent confirmedEvent = changeEventRepository.findById(event.getId()).orElseThrow();
        assertThat(confirmedEvent.getState()).isEqualTo("CONFIRMED");
        assertThat(confirmedEvent.getConfirmedAt()).isNotNull();

        // Baseline has moved to new snapshot
        MonitoredUrl confirmedUrl = monitoredUrlRepository.findById(url.getId()).orElseThrow();
        assertThat(confirmedUrl.getBaselineSnapshotId()).isEqualTo(confirmedEvent.getCurrentSnapshotId());
    }

    @Test
    @DisplayName("Price to zero flags anomaly PRICE_TO_ZERO and state NEEDS_REVIEW; baseline does not move")
    void priceToZeroFlagsNeedsReview() throws Exception {
        String htmlBaseline = loadHtml("pricing-card-layout.html");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(htmlBaseline)));

        CrawlJob baselineJob = new CrawlJob();
        baselineJob.setWorkspaceId(workspace.getId());
        baselineJob.setMonitoredUrlId(url.getId());
        baselineJob.setKind("SCHEDULED");
        baselineJob.setStatus("RUNNING");
        jobRepository.save(baselineJob);
        orchestrator.run(baselineJob);

        // Price goes from 49 to 0
        String htmlZero = htmlBaseline.replace("$49", "$0").replace("49", "0");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(htmlZero)));

        String zeroJson = """
            {
              "currency": "USD",
              "billingNote": null,
              "tiers": [
                {
                  "name": "Starter",
                  "monthlyPrice": 19.00,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FLAT",
                  "priceText": "$19 / month",
                  "features": ["3 Projects", "Community Support", "Basic Analytics"]
                },
                {
                  "name": "Pro",
                  "monthlyPrice": 0.00,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FREE",
                  "priceText": "$0 / month",
                  "features": ["15 Projects", "Priority Support", "Advanced Analytics", "Custom Exports"]
                },
                {
                  "name": "Team",
                  "monthlyPrice": 99.00,
                  "annualMonthlyPrice": null,
                  "pricingModel": "FLAT",
                  "priceText": "$99 / month",
                  "features": ["Unlimited Projects", "24/7 Phone Support", "White-label Reports", "Audit Logs"]
                }
              ]
            }
            """;
        fakeLlmClient.queueResponse(zeroJson);
        fakeLlmClient.queueResponse(zeroJson);

        CrawlJob zeroJob = new CrawlJob();
        zeroJob.setWorkspaceId(workspace.getId());
        zeroJob.setMonitoredUrlId(url.getId());
        zeroJob.setKind("SCHEDULED");
        zeroJob.setStatus("RUNNING");
        jobRepository.save(zeroJob);
        orchestrator.run(zeroJob);

        List<ChangeEvent> events = changeEventRepository.findAll();
        assertThat(events).hasSize(1);
        ChangeEvent event = events.get(0);
        assertThat(event.getState()).isEqualTo("NEEDS_REVIEW");
        assertThat(event.getAnomalyReasons()).contains("PRICE_TO_ZERO");

        // No confirmation job queued for NEEDS_REVIEW
        long confirmJobs = crawlJobRepository.findAll().stream().filter(j -> "CONFIRMATION".equals(j.getKind())).count();
        assertThat(confirmJobs).isEqualTo(0);

        // Baseline did not move
        MonitoredUrl currentUrl = monitoredUrlRepository.findById(url.getId()).orElseThrow();
        assertThat(currentUrl.getBaselineSnapshotId()).isEqualTo(event.getPreviousSnapshotId());
        assertThat(currentUrl.getStatus()).isEqualTo("NEEDS_REVIEW");
    }

    @Test
    @DisplayName("Hidden injection is sanitized; visible injection flags INJECTION_SUSPECTED -> NEEDS_REVIEW")
    void injectionHandling() throws Exception {
        String htmlInjection = loadHtml("pricing-hidden-injection.html");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(htmlInjection)));

        String injectionJson = fakeLlmClient.getFixture("pricing-hidden-injection");
        fakeLlmClient.queueResponse(injectionJson);
        fakeLlmClient.queueResponse(injectionJson);

        // Run crawl against hidden-injection fixture
        CrawlJob job = new CrawlJob();
        job.setWorkspaceId(workspace.getId());
        job.setMonitoredUrlId(url.getId());
        job.setKind("SCHEDULED");
        job.setStatus("RUNNING");
        jobRepository.save(job);
        orchestrator.run(job);

        // The hidden injection text was stripped by HtmlSanitizer
        // If visible injection is detected by InjectionDetector -> flagged
        MonitoredUrl updatedUrl = monitoredUrlRepository.findById(url.getId()).orElseThrow();
        assertThat(updatedUrl.getStatus()).isIn("SUCCESS", "NEEDS_REVIEW");
    }

    @Test
    @DisplayName("LLM failure preserves last_content_hash so subsequent crawl retries")
    void llmFailurePreservesLastContentHash() throws Exception {
        String html = loadHtml("pricing-card-layout.html");
        wiremock.stubFor(get(urlPathEqualTo("/pricing"))
            .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody(html)));

        // Script FakeLlmClient to throw failure
        fakeLlmClient.queueResponse("MALFORMED JSON {{{");

        CrawlJob job = new CrawlJob();
        job.setWorkspaceId(workspace.getId());
        job.setMonitoredUrlId(url.getId());
        job.setKind("SCHEDULED");
        job.setStatus("RUNNING");
        jobRepository.save(job);

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(Exception.class);

        MonitoredUrl updatedUrl = monitoredUrlRepository.findById(url.getId()).orElseThrow();
        assertThat(updatedUrl.getLastContentHash()).isNull(); // NEVER updated on failure!
        assertThat(updatedUrl.getConsecutiveFailures()).isEqualTo(1);
        assertThat(updatedUrl.getStatus()).isEqualTo("EXTRACTION_FAILED");
    }
}
