package com.marketscout.crawl;

import com.marketscout.alert.AlertOutbox;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.change.ConfirmationService;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.content.ContentPipeline;
import com.marketscout.content.ProcessedContent;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.diff.DiffResult;
import com.marketscout.diff.PricingDiff;
import com.marketscout.diff.PricingDiffService;
import com.marketscout.diff.Severity;
import com.marketscout.extract.*;
import com.marketscout.fetch.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CrawlOrchestratorUnitTest {

    @Mock private UrlPolicy urlPolicy;
    @Mock private RobotsService robotsService;
    @Mock private DomainRateLimiter domainRateLimiter;
    @Mock private SafeHttpClient safeHttpClient;
    @Mock private ContentPipeline contentPipeline;
    @Mock private PricingExtractor pricingExtractor;
    @Mock private PricingDiffService pricingDiffService;
    @Mock private TierNormalizer tierNormalizer;
    @Mock private UsageService usageService;
    @Mock private AlertOutbox alertOutbox;
    @Mock private CrawlMetrics crawlMetrics;
    @Mock private MonitoredUrlRepository monitoredUrlRepository;
    @Mock private CrawlSnapshotRepository crawlSnapshotRepository;
    @Mock private ChangeEventRepository changeEventRepository;
    @Mock private PricePointRepository pricePointRepository;
    @Mock private CrawlJobRepository crawlJobRepository;
    @Mock private ConfirmationService confirmationService;

    private ObjectMapper objectMapper = JsonMapper.builder().build();
    private CrawlOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new CrawlOrchestrator(
            urlPolicy,
            robotsService,
            domainRateLimiter,
            safeHttpClient,
            contentPipeline,
            pricingExtractor,
            pricingDiffService,
            tierNormalizer,
            usageService,
            alertOutbox,
            crawlMetrics,
            monitoredUrlRepository,
            crawlSnapshotRepository,
            changeEventRepository,
            pricePointRepository,
            crawlJobRepository,
            confirmationService,
            objectMapper,
            null, // no transaction manager in unit tests -> runs direct
            15
        );

        lenient().when(crawlSnapshotRepository.save(any(CrawlSnapshot.class))).thenAnswer(invocation -> {
            CrawlSnapshot s = invocation.getArgument(0);
            if (s.getId() == null) s.setId(UUID.randomUUID());
            return s;
        });

        lenient().when(changeEventRepository.save(any(ChangeEvent.class))).thenAnswer(invocation -> {
            ChangeEvent e = invocation.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            return e;
        });
        lenient().when(changeEventRepository.saveAndFlush(any(ChangeEvent.class))).thenAnswer(invocation -> {
            ChangeEvent e = invocation.getArgument(0);
            if (e.getId() == null) e.setId(UUID.randomUUID());
            return e;
        });
    }

    @Test
    @DisplayName("execute delegates CONFIRMATION job to confirmationService")
    void executeDelegatesConfirmation() throws Exception {
        CrawlJob job = new CrawlJob();
        job.setKind("CONFIRMATION");
        orchestrator.execute(job);
        verify(confirmationService).processConfirmation(job);
    }

    @Test
    @DisplayName("Inactive URL is skipped")
    void inactiveUrlSkipped() throws Exception {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setActive(false);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));

        orchestrator.run(job);

        verifyNoInteractions(safeHttpClient, crawlMetrics);
    }

    @Test
    @DisplayName("URL blocked by policy marks URL_BLOCKED and increments blocked metric")
    void urlBlockedByPolicy() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://internal.lan");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        doThrow(new UrlBlockedException("Blocked")).when(urlPolicy).validate(anyString());

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Blocked");

        verify(crawlMetrics).incrementBlocked();
        assertThat(url.getStatus()).isEqualTo("FETCH_FAILED");
        assertThat(url.getLastErrorCode()).isEqualTo("URL_BLOCKED");
        verify(monitoredUrlRepository).save(url);
    }

    @Test
    @DisplayName("Robots.txt disallowed marks DISALLOWED_BY_ROBOTS")
    void robotsDisallowed() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(false);

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Disallowed by robots.txt");

        verify(crawlMetrics).incrementBlocked();
        assertThat(url.getStatus()).isEqualTo("DISALLOWED_BY_ROBOTS");
    }

    @Test
    @DisplayName("Fetch returning 403 marks BLOCKED_BY_WAF")
    void fetchBlockedByWaf() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 403, "text/html", "WAF", Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Blocked by WAF");

        verify(crawlMetrics).incrementBlocked();
        assertThat(url.getStatus()).isEqualTo("BLOCKED_BY_WAF");
    }

    @Test
    @DisplayName("Fetch returning 500 marks FETCH_FAILED")
    void fetchServerError() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 500, "text/html", "Error", Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("HTTP error 500");

        verify(crawlMetrics).incrementFailed();
        assertThat(url.getStatus()).isEqualTo("FETCH_FAILED");
    }

    @Test
    @DisplayName("Subsequent crawl with diff empty marks UNCHANGED")
    void diffEmptyMarksUnchanged() throws Exception {
        UUID urlId = UUID.randomUUID();
        UUID baselineSnapshotId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);
        url.setBaselineSnapshotId(baselineSnapshotId);
        url.setLastContentHash("old-hash");

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 200, "text/html", "<html>...</html>", Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        ProcessedContent processed = new ProcessedContent("markdown", "new-hash", false, false);
        when(contentPipeline.process(anyString())).thenReturn(processed);

        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(
            new PlanTier("Starter", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of("Basic"))
        ));
        ExtractionOutcome outcome = new ExtractionOutcome(snapshot, null, ConsensusStatus.AGREED, 100, 50, 2);
        when(pricingExtractor.extract(eq(processed), eq(true))).thenReturn(outcome);

        CrawlSnapshot baselineSnapshot = new CrawlSnapshot();
        baselineSnapshot.setId(baselineSnapshotId);
        baselineSnapshot.setExtractedData(objectMapper.writeValueAsString(snapshot));
        when(crawlSnapshotRepository.findById(baselineSnapshotId)).thenReturn(Optional.of(baselineSnapshot));

        DiffResult emptyDiff = new DiffResult(
            new PricingDiff(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, List.of()),
            Severity.LOW,
            List.of(),
            "No changes",
            true
        );
        when(pricingDiffService.evaluate(any(), any(), any())).thenReturn(emptyDiff);

        orchestrator.run(job);

        assertThat(url.getStatus()).isEqualTo("UNCHANGED");
        verify(crawlMetrics).incrementUnchanged();
    }

    @Test
    @DisplayName("Immediate confirmation when confirmDelayMinutes is 0 confirms HIGH change without queuing job")
    void immediateConfirmationWhenDelayZero() throws Exception {
        CrawlOrchestrator instantOrchestrator = new CrawlOrchestrator(
            urlPolicy,
            robotsService,
            domainRateLimiter,
            safeHttpClient,
            contentPipeline,
            pricingExtractor,
            pricingDiffService,
            tierNormalizer,
            usageService,
            alertOutbox,
            crawlMetrics,
            monitoredUrlRepository,
            crawlSnapshotRepository,
            changeEventRepository,
            pricePointRepository,
            crawlJobRepository,
            confirmationService,
            objectMapper,
            null,
            0 // confirmDelayMinutes = 0
        );

        UUID urlId = UUID.randomUUID();
        UUID baselineSnapshotId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);
        url.setBaselineSnapshotId(baselineSnapshotId);
        url.setLastContentHash("old-hash");

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 200, "text/html", "<html>...</html>", Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        ProcessedContent processed = new ProcessedContent("markdown", "new-hash", false, false);
        when(contentPipeline.process(anyString())).thenReturn(processed);

        PricingSnapshot snapshot = new PricingSnapshot("USD", null, List.of(
            new PlanTier("Starter", BigDecimal.TEN, null, PricingModel.FLAT, "$10", List.of("Basic"))
        ));
        ExtractionOutcome outcome = new ExtractionOutcome(snapshot, null, ConsensusStatus.AGREED, 100, 50, 2);
        when(pricingExtractor.extract(eq(processed), eq(true))).thenReturn(outcome);

        CrawlSnapshot baselineSnapshot = new CrawlSnapshot();
        baselineSnapshot.setId(baselineSnapshotId);
        baselineSnapshot.setExtractedData(objectMapper.writeValueAsString(snapshot));
        when(crawlSnapshotRepository.findById(baselineSnapshotId)).thenReturn(Optional.of(baselineSnapshot));

        DiffResult highDiff = new DiffResult(
            new PricingDiff(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, List.of()),
            Severity.HIGH,
            List.of(),
            "Price changed",
            false
        );
        when(pricingDiffService.evaluate(any(), any(), any())).thenReturn(highDiff);

        instantOrchestrator.run(job);

        verify(changeEventRepository).saveAndFlush(any(ChangeEvent.class));
        verify(alertOutbox).enqueue(any(ChangeEvent.class));
        verify(crawlMetrics).incrementSuccess();
        // Zero confirmation jobs queued because delay is 0
        verifyNoInteractions(crawlJobRepository);
    }

    @Test
    @DisplayName("Rate limiter interrupted throws CrawlException")
    void rateLimiterInterrupted() throws Exception {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);
        doThrow(new InterruptedException("Interrupted")).when(domainRateLimiter).acquire(anyString());

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Interrupted during rate limit delay");
    }

    @Test
    @DisplayName("Fetch exception with WAF marks BLOCKED_BY_WAF")
    void fetchExceptionWithWaf() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);
        when(safeHttpClient.fetch(anyString())).thenThrow(new RuntimeException("Cloudflare WAF challenge"));

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Fetch failed");

        verify(crawlMetrics).incrementBlocked();
        assertThat(url.getStatus()).isEqualTo("BLOCKED_BY_WAF");
    }

    @Test
    @DisplayName("Fetch returning 429 marks BLOCKED_BY_WAF")
    void fetchRateLimited429() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 429, "text/html", "Rate limit", Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Blocked by WAF (status 429)");

        verify(crawlMetrics).incrementBlocked();
        assertThat(url.getStatus()).isEqualTo("BLOCKED_BY_WAF");
    }

    @Test
    @DisplayName("Extraction throwing budget exhausted flags BUDGET_EXCEEDED")
    void extractionBudgetExhausted() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenReturn(true);

        FetchResult fetchResult = new FetchResult("https://example.com/pricing", 200, "text/html", "<html>...</html>", Map.of());
        when(safeHttpClient.fetch(anyString())).thenReturn(fetchResult);

        ProcessedContent processed = new ProcessedContent("markdown", "new-hash", false, false);
        when(contentPipeline.process(anyString())).thenReturn(processed);

        when(pricingExtractor.extract(any(), anyBoolean())).thenThrow(new IllegalStateException("Daily LLM budget exhausted"));

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Extraction failed");

        verify(crawlMetrics).incrementFailed();
        assertThat(url.getStatus()).isEqualTo("BUDGET_EXCEEDED");
    }

    @Test
    @DisplayName("RobotsService throwing unexpected exception marks FETCH_FAILED")
    void robotsUnexpectedException() {
        UUID urlId = UUID.randomUUID();
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(urlId);

        MonitoredUrl url = new MonitoredUrl();
        url.setId(urlId);
        url.setUrl("https://example.com/pricing");
        url.setActive(true);

        when(monitoredUrlRepository.findById(urlId)).thenReturn(Optional.of(url));
        when(robotsService.isAllowed(anyString())).thenThrow(new RuntimeException("Connection reset"));

        assertThatThrownBy(() -> orchestrator.run(job))
            .isInstanceOf(CrawlException.class)
            .hasMessageContaining("Failed checking robots.txt");

        verify(crawlMetrics).incrementFailed();
        assertThat(url.getStatus()).isEqualTo("FETCH_FAILED");
    }
}
