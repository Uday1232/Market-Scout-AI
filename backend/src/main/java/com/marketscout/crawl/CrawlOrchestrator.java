package com.marketscout.crawl;

import com.marketscout.alert.AlertOutbox;
import com.marketscout.change.ChangeEvent;
import com.marketscout.change.ChangeEventRepository;
import com.marketscout.change.ConfirmationService;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.content.ContentPipeline;
import com.marketscout.content.ProcessedContent;
import com.marketscout.dashboard.PricePoint;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.diff.DiffContext;
import com.marketscout.diff.DiffResult;
import com.marketscout.diff.PricingDiffService;
import com.marketscout.diff.Severity;
import com.marketscout.extract.*;
import com.marketscout.fetch.DomainRateLimiter;
import com.marketscout.fetch.FetchResult;
import com.marketscout.fetch.RobotsService;
import com.marketscout.fetch.SafeHttpClient;
import com.marketscout.fetch.UrlBlockedException;
import com.marketscout.fetch.UrlPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class CrawlOrchestrator implements JobExecutor {

    private static final Logger log = LoggerFactory.getLogger(CrawlOrchestrator.class);

    private final UrlPolicy urlPolicy;
    private final RobotsService robotsService;
    private final DomainRateLimiter domainRateLimiter;
    private final SafeHttpClient safeHttpClient;
    private final ContentPipeline contentPipeline;
    private final PricingExtractor pricingExtractor;
    private final PricingDiffService pricingDiffService;
    private final TierNormalizer tierNormalizer;
    private final UsageService usageService;
    private final AlertOutbox alertOutbox;
    private final CrawlMetrics crawlMetrics;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final CrawlSnapshotRepository crawlSnapshotRepository;
    private final ChangeEventRepository changeEventRepository;
    private final PricePointRepository pricePointRepository;
    private final CrawlJobRepository crawlJobRepository;
    private final ConfirmationService confirmationService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final int confirmDelayMinutes;
    private final ConfirmationPolicy confirmationPolicy;

    @Autowired
    public CrawlOrchestrator(
        UrlPolicy urlPolicy,
        RobotsService robotsService,
        DomainRateLimiter domainRateLimiter,
        SafeHttpClient safeHttpClient,
        ContentPipeline contentPipeline,
        PricingExtractor pricingExtractor,
        PricingDiffService pricingDiffService,
        TierNormalizer tierNormalizer,
        UsageService usageService,
        AlertOutbox alertOutbox,
        CrawlMetrics crawlMetrics,
        MonitoredUrlRepository monitoredUrlRepository,
        CrawlSnapshotRepository crawlSnapshotRepository,
        ChangeEventRepository changeEventRepository,
        PricePointRepository pricePointRepository,
        CrawlJobRepository crawlJobRepository,
        ConfirmationService confirmationService,
        @Autowired(required = false) ObjectMapper objectMapper,
        @Autowired(required = false) PlatformTransactionManager transactionManager,
        @Value("${app.crawl.confirm-delay-minutes:15}") int confirmDelayMinutes,
        @Autowired(required = false) ConfirmationPolicy confirmationPolicy
    ) {
        this.urlPolicy = urlPolicy;
        this.robotsService = robotsService;
        this.domainRateLimiter = domainRateLimiter;
        this.safeHttpClient = safeHttpClient;
        this.contentPipeline = contentPipeline;
        this.pricingExtractor = pricingExtractor;
        this.pricingDiffService = pricingDiffService;
        this.tierNormalizer = tierNormalizer;
        this.usageService = usageService;
        this.alertOutbox = alertOutbox;
        this.crawlMetrics = crawlMetrics;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.crawlSnapshotRepository = crawlSnapshotRepository;
        this.changeEventRepository = changeEventRepository;
        this.pricePointRepository = pricePointRepository;
        this.crawlJobRepository = crawlJobRepository;
        this.confirmationService = confirmationService;
        this.objectMapper = objectMapper != null ? objectMapper : JsonMapper.builder().build();
        this.transactionManager = transactionManager;
        this.confirmDelayMinutes = confirmDelayMinutes;
        this.confirmationPolicy = confirmationPolicy;
    }

    public CrawlOrchestrator(
        UrlPolicy urlPolicy,
        RobotsService robotsService,
        DomainRateLimiter domainRateLimiter,
        SafeHttpClient safeHttpClient,
        ContentPipeline contentPipeline,
        PricingExtractor pricingExtractor,
        PricingDiffService pricingDiffService,
        TierNormalizer tierNormalizer,
        UsageService usageService,
        AlertOutbox alertOutbox,
        CrawlMetrics crawlMetrics,
        MonitoredUrlRepository monitoredUrlRepository,
        CrawlSnapshotRepository crawlSnapshotRepository,
        ChangeEventRepository changeEventRepository,
        PricePointRepository pricePointRepository,
        CrawlJobRepository crawlJobRepository,
        ConfirmationService confirmationService,
        ObjectMapper objectMapper,
        PlatformTransactionManager transactionManager,
        int confirmDelayMinutes
    ) {
        this(urlPolicy, robotsService, domainRateLimiter, safeHttpClient, contentPipeline,
             pricingExtractor, pricingDiffService, tierNormalizer, usageService, alertOutbox,
             crawlMetrics, monitoredUrlRepository, crawlSnapshotRepository, changeEventRepository,
             pricePointRepository, crawlJobRepository, confirmationService, objectMapper,
             transactionManager, confirmDelayMinutes, null);
    }

    @Override
    public void execute(CrawlJob job) throws Exception {
        if ("CONFIRMATION".equalsIgnoreCase(job.getKind())) {
            confirmationService.processConfirmation(job);
        } else {
            run(job);
        }
    }

    public void run(CrawlJob job) throws Exception {
        MonitoredUrl url = monitoredUrlRepository.findById(job.getMonitoredUrlId())
            .orElseThrow(() -> new IllegalArgumentException("MonitoredUrl not found: " + job.getMonitoredUrlId()));

        if (!url.isActive()) {
            log.info("[CrawlOrchestrator] Skipping inactive monitored URL {}", url.getId());
            return;
        }

        String targetUrl = url.getUrl();
        String host = URI.create(targetUrl).getHost();

        // 1. URL Policy check
        try {
            urlPolicy.validate(targetUrl);
        } catch (UrlBlockedException ube) {
            persistFailure(url, "FETCH_FAILED", "URL_BLOCKED");
            crawlMetrics.incrementBlocked();
            throw new CrawlException("URL_BLOCKED", ube.getMessage(), ube);
        }

        // 2. Robots.txt check
        try {
            if (!robotsService.isAllowed(targetUrl)) {
                persistFailure(url, "DISALLOWED_BY_ROBOTS", "DISALLOWED_BY_ROBOTS");
                crawlMetrics.incrementBlocked();
                throw new CrawlException("DISALLOWED_BY_ROBOTS", "Disallowed by robots.txt: " + targetUrl);
            }
        } catch (CrawlException ce) {
            throw ce;
        } catch (Exception e) {
            persistFailure(url, "FETCH_FAILED", "FETCH_FAILED");
            crawlMetrics.incrementFailed();
            throw new CrawlException("FETCH_FAILED", "Failed checking robots.txt: " + e.getMessage(), e);
        }

        // 3. Domain rate limit
        try {
            domainRateLimiter.acquire(host);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CrawlException("INTERNAL_ERROR", "Interrupted during rate limit delay", e);
        }

        // 4. SafeHttpClient fetch OUTSIDE database transaction
        FetchResult fetchResult;
        try {
            fetchResult = safeHttpClient.fetch(targetUrl);
        } catch (Exception e) {
            String errCode = (e.getMessage() != null && e.getMessage().contains("WAF")) ? "BLOCKED_BY_WAF" : "FETCH_FAILED";
            persistFailure(url, errCode, errCode);
            if ("BLOCKED_BY_WAF".equals(errCode)) {
                crawlMetrics.incrementBlocked();
            } else {
                crawlMetrics.incrementFailed();
            }
            throw new CrawlException(errCode, "Fetch failed: " + e.getMessage(), e);
        }

        if (fetchResult.statusCode() == 403 || fetchResult.statusCode() == 429) {
            persistFailure(url, "BLOCKED_BY_WAF", "BLOCKED_BY_WAF");
            crawlMetrics.incrementBlocked();
            throw new CrawlException("BLOCKED_BY_WAF", "Blocked by WAF (status " + fetchResult.statusCode() + ")");
        }

        if (fetchResult.statusCode() >= 400) {
            persistFailure(url, "FETCH_FAILED", "FETCH_FAILED");
            crawlMetrics.incrementFailed();
            throw new CrawlException("FETCH_FAILED", "HTTP error " + fetchResult.statusCode());
        }

        // 5. Content processing OUTSIDE transaction
        ProcessedContent processed = contentPipeline.process(fetchResult.body());
        String hash = processed.hash();

        // 6. Content hash comparison: unchanged check
        if (hash.equals(url.getLastContentHash()) || hash.equals(url.getDismissedContentHash())) {
            runInTransaction(() -> {
                markJobDone(job);
                url.setStatus("UNCHANGED");
                url.setLastCrawledAt(Instant.now());
                url.setConsecutiveFailures(0);
                url.setLastErrorCode(null);
                monitoredUrlRepository.save(url);
            });
            crawlMetrics.incrementUnchanged();
            crawlMetrics.incrementLlmCallsAvoided(2.0);
            log.info("[CrawlOrchestrator] Content unchanged for URL {} (hash: {})", url.getId(), hash);
            return;
        }

        // 7. LLM Extraction OUTSIDE transaction
        boolean hasBaseline = url.getBaselineSnapshotId() != null;
        ExtractionOutcome outcome;
        UsageService.CURRENT_WORKSPACE.set(url.getWorkspaceId());
        try {
            outcome = pricingExtractor.extract(processed, hasBaseline);
        } catch (Exception e) {
            log.error("[CrawlOrchestrator] Extraction error for URL {}: {}", url.getId(), e.getMessage(), e);
            String errCode = (e.getMessage() != null && e.getMessage().contains("budget"))
                ? "BUDGET_EXCEEDED"
                : "EXTRACTION_FAILED";
            persistFailure(url, errCode, errCode);
            crawlMetrics.incrementFailed();
            throw new CrawlException(errCode, "Extraction failed: " + e.getMessage(), e);
        } finally {
            UsageService.CURRENT_WORKSPACE.remove();
        }

        usageService.recordTokens(url.getWorkspaceId(), outcome.promptTokens(), outcome.completionTokens());
        crawlMetrics.incrementLlmCalls(outcome.llmCalls());
        PricingSnapshot candidate = outcome.snapshot();

        // 8. Single DB Transaction to persist results
        if (!hasBaseline) {
            // First ever successful crawl: create baseline, write price_points, NO change event
            runInTransaction(() -> {
                markJobDone(job);
                CrawlSnapshot snapshot = createSnapshot(url, hash, candidate, outcome, processed);
                snapshot = crawlSnapshotRepository.save(snapshot);

                savePricePoints(snapshot, candidate, url);

                url.setStatus("SUCCESS");
                url.setBaselineSnapshotId(snapshot.getId());
                url.setLatestSnapshotId(snapshot.getId());
                url.setLastContentHash(hash);
                url.setLastCleanedMarkdown(processed.markdown());
                url.setLastCrawledAt(Instant.now());
                url.setConsecutiveFailures(0);
                url.setLastErrorCode(null);
                monitoredUrlRepository.save(url);
            });
            crawlMetrics.incrementSuccess();
            log.info("[CrawlOrchestrator] First crawl successful; baseline established for URL {}", url.getId());
            return;
        }

        // Subsequent crawl with baseline: evaluate diff
        CrawlSnapshot baselineSnapshot = crawlSnapshotRepository.findById(url.getBaselineSnapshotId())
            .orElseThrow(() -> new IllegalStateException("Baseline snapshot not found: " + url.getBaselineSnapshotId()));
        PricingSnapshot baseline = objectMapper.readValue(baselineSnapshot.getExtractedData(), PricingSnapshot.class);

        boolean extractionUnstable = outcome.consensusStatus() == ConsensusStatus.EXTRACTION_UNSTABLE;
        DiffContext diffContext = new DiffContext(processed.truncated(), processed.injectionSuspected(), extractionUnstable);
        DiffResult diffResult = pricingDiffService.evaluate(baseline, candidate, diffContext);

        if (diffResult.isEmpty()) {
            runInTransaction(() -> {
                markJobDone(job);
                CrawlSnapshot snapshot = createSnapshot(url, hash, candidate, outcome, processed);
                snapshot = crawlSnapshotRepository.save(snapshot);

                url.setStatus("UNCHANGED");
                url.setLatestSnapshotId(snapshot.getId());
                url.setLastContentHash(hash);
                url.setLastCleanedMarkdown(processed.markdown());
                url.setLastCrawledAt(Instant.now());
                url.setConsecutiveFailures(0);
                url.setLastErrorCode(null);
                monitoredUrlRepository.save(url);
            });
            crawlMetrics.incrementUnchanged();
            log.info("[CrawlOrchestrator] Diff empty; recorded UNCHANGED for URL {}", url.getId());

        } else if (!diffResult.anomalies().isEmpty()) {
            // Anomaly detected -> NEEDS_REVIEW, baseline does not move, no confirmation job
            runInTransaction(() -> {
                markJobDone(job);
                CrawlSnapshot snapshot = createSnapshot(url, hash, candidate, outcome, processed);
                snapshot = crawlSnapshotRepository.save(snapshot);

                ChangeEvent event = new ChangeEvent();
                event.setWorkspaceId(url.getWorkspaceId());
                event.setMonitoredUrlId(url.getId());
                event.setPreviousSnapshotId(baselineSnapshot.getId());
                event.setCurrentSnapshotId(snapshot.getId());
                event.setSeverity(diffResult.severity().name());
                event.setState("NEEDS_REVIEW");
                try {
                    event.setAnomalyReasons(objectMapper.writeValueAsString(diffResult.anomalies().stream().map(Enum::name).toList()));
                    event.setDiffPayload(objectMapper.writeValueAsString(diffResult.diff()));
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize diff or anomalies", e);
                }
                event.setSummaryText(diffResult.summary());
                event.setRead(false);
                event.setDetectedAt(Instant.now());
                changeEventRepository.saveAndFlush(event);

                url.setStatus("NEEDS_REVIEW");
                url.setLatestSnapshotId(snapshot.getId());
                url.setLastContentHash(hash);
                url.setLastCleanedMarkdown(processed.markdown());
                url.setLastCrawledAt(Instant.now());
                url.setConsecutiveFailures(0);
                url.setLastErrorCode(null);
                monitoredUrlRepository.save(url);
            });
            crawlMetrics.incrementSuccess();
            log.info("[CrawlOrchestrator] Anomalies detected for URL {}; flagged NEEDS_REVIEW", url.getId());

        } else if (diffResult.severity() == Severity.HIGH && getEffectiveConfirmDelayMinutes(url.getWorkspaceId()) > 0) {
            int delayMinutes = getEffectiveConfirmDelayMinutes(url.getWorkspaceId());
            // HIGH severity without anomalies -> PENDING_CONFIRMATION and queue confirmation job
            runInTransaction(() -> {
                markJobDone(job);
                CrawlSnapshot snapshot = createSnapshot(url, hash, candidate, outcome, processed);
                snapshot = crawlSnapshotRepository.save(snapshot);

                ChangeEvent event = new ChangeEvent();
                event.setWorkspaceId(url.getWorkspaceId());
                event.setMonitoredUrlId(url.getId());
                event.setPreviousSnapshotId(baselineSnapshot.getId());
                event.setCurrentSnapshotId(snapshot.getId());
                event.setSeverity(diffResult.severity().name());
                event.setState("PENDING_CONFIRMATION");
                event.setAnomalyReasons("[]");
                try {
                    event.setDiffPayload(objectMapper.writeValueAsString(diffResult.diff()));
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize diff", e);
                }
                event.setSummaryText(diffResult.summary());
                event.setRead(false);
                event.setDetectedAt(Instant.now());
                event = changeEventRepository.saveAndFlush(event);

                CrawlJob confirmJob = new CrawlJob();
                confirmJob.setWorkspaceId(url.getWorkspaceId());
                confirmJob.setMonitoredUrlId(url.getId());
                confirmJob.setKind("CONFIRMATION");
                confirmJob.setStatus("QUEUED");
                confirmJob.setRelatedChangeEventId(event.getId());
                confirmJob.setRunAt(Instant.now().plus(Duration.ofMinutes(delayMinutes)));
                crawlJobRepository.save(confirmJob);

                url.setStatus("QUEUED");
                url.setLatestSnapshotId(snapshot.getId());
                url.setLastContentHash(hash);
                url.setLastCleanedMarkdown(processed.markdown());
                url.setLastCrawledAt(Instant.now());
                url.setConsecutiveFailures(0);
                url.setLastErrorCode(null);
                monitoredUrlRepository.save(url);
            });
            crawlMetrics.incrementSuccess();
            log.info("[CrawlOrchestrator] HIGH change for URL {}; queued confirmation job", url.getId());

        } else {
            // Confirmed immediately (confirmDelayMinutes <= 0 or MEDIUM/LOW severity)
            runInTransaction(() -> {
                markJobDone(job);
                CrawlSnapshot snapshot = createSnapshot(url, hash, candidate, outcome, processed);
                snapshot = crawlSnapshotRepository.save(snapshot);

                ChangeEvent event = new ChangeEvent();
                event.setWorkspaceId(url.getWorkspaceId());
                event.setMonitoredUrlId(url.getId());
                event.setPreviousSnapshotId(baselineSnapshot.getId());
                event.setCurrentSnapshotId(snapshot.getId());
                event.setSeverity(diffResult.severity().name());
                event.setState("CONFIRMED");
                event.setConfirmedAt(Instant.now());
                event.setAnomalyReasons("[]");
                try {
                    event.setDiffPayload(objectMapper.writeValueAsString(diffResult.diff()));
                } catch (Exception e) {
                    throw new RuntimeException("Failed to serialize diff", e);
                }
                event.setSummaryText(diffResult.summary());
                event.setRead(false);
                event.setDetectedAt(Instant.now());
                event = changeEventRepository.saveAndFlush(event);

                savePricePoints(snapshot, candidate, url);

                url.setStatus("SUCCESS");
                url.setBaselineSnapshotId(snapshot.getId());
                url.setLatestSnapshotId(snapshot.getId());
                url.setLastContentHash(hash);
                url.setLastCleanedMarkdown(processed.markdown());
                url.setLastCrawledAt(Instant.now());
                url.setConsecutiveFailures(0);
                url.setLastErrorCode(null);
                monitoredUrlRepository.save(url);

                alertOutbox.enqueue(event);
            });
            crawlMetrics.incrementSuccess();
            log.info("[CrawlOrchestrator] Change confirmed for URL {}", url.getId());
        }
    }

    private CrawlSnapshot createSnapshot(
        MonitoredUrl url,
        String hash,
        PricingSnapshot candidate,
        ExtractionOutcome outcome,
        ProcessedContent processed
    ) {
        CrawlSnapshot snapshot = new CrawlSnapshot();
        snapshot.setWorkspaceId(url.getWorkspaceId());
        snapshot.setMonitoredUrlId(url.getId());
        snapshot.setContentHash(hash);
        try {
            snapshot.setExtractedData(objectMapper.writeValueAsString(candidate));
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize extracted data", e);
        }
        snapshot.setExtractionMethod("LLM");
        snapshot.setPromptTokens(outcome.promptTokens());
        snapshot.setCompletionTokens(outcome.completionTokens());
        snapshot.setSourceTruncated(processed.truncated());
        snapshot.setInjectionSuspected(processed.injectionSuspected());
        snapshot.setCrawledAt(Instant.now());
        return snapshot;
    }

    private void savePricePoints(CrawlSnapshot snapshot, PricingSnapshot candidate, MonitoredUrl url) {
        NormalizedSnapshot normalized = tierNormalizer.normalize(candidate);
        List<PricePoint> pricePoints = new ArrayList<>();
        if (normalized != null && normalized.tiers() != null) {
            for (NormalizedTier tier : normalized.tiers()) {
                PricePoint pp = new PricePoint();
                pp.setSnapshotId(snapshot.getId());
                pp.setMonitoredUrlId(url.getId());
                pp.setWorkspaceId(url.getWorkspaceId());
                pp.setTierKey(tier.tierKey());
                pp.setTierName(tier.rawTier().name());
                pp.setTierRank((short) (tier.tierRank() != null ? tier.tierRank() : 0));
                pp.setMonthlyPrice(tier.rawTier().monthlyPrice());
                pp.setAnnualMonthlyPrice(tier.rawTier().annualMonthlyPrice());
                pp.setCurrency(candidate.currency());
                pp.setPricingModel(tier.rawTier().pricingModel() != null ? tier.rawTier().pricingModel().name() : "FLAT");
                pp.setPriceText(tier.rawTier().priceText());
                pp.setRecordedAt(Instant.now());
                pricePoints.add(pp);
            }
        }
        pricePointRepository.saveAll(pricePoints);
    }

    private void persistFailure(MonitoredUrl url, String status, String errorCode) {
        runInTransaction(() -> {
            url.setStatus(status);
            url.setLastErrorCode(errorCode);
            url.setConsecutiveFailures(url.getConsecutiveFailures() + 1);
            url.setLastCrawledAt(Instant.now());
            // Never update lastContentHash on failure!
            monitoredUrlRepository.save(url);
        });
    }

    private void markJobDone(CrawlJob job) {
        if (job != null && job.getId() != null) {
            job.setStatus("DONE");
            job.setFinishedAt(Instant.now());
            crawlJobRepository.saveAndFlush(job);
        }
    }

    private int getEffectiveConfirmDelayMinutes(UUID workspaceId) {
        if (confirmationPolicy != null) {
            return confirmationPolicy.getDelayMinutes(workspaceId);
        }
        return confirmDelayMinutes;
    }

    private void runInTransaction(Runnable action) {
        if (transactionManager != null) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> action.run());
        } else {
            action.run();
        }
    }
}
