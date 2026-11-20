package com.marketscout.change;

import com.marketscout.alert.AlertOutbox;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.content.ContentPipeline;
import com.marketscout.content.ProcessedContent;
import com.marketscout.crawl.CrawlJob;
import com.marketscout.crawl.CrawlMetrics;
import com.marketscout.crawl.CrawlSnapshot;
import com.marketscout.crawl.CrawlSnapshotRepository;
import com.marketscout.dashboard.PricePoint;
import com.marketscout.dashboard.PricePointRepository;
import com.marketscout.extract.NormalizedSnapshot;
import com.marketscout.extract.NormalizedTier;
import com.marketscout.extract.PricingSnapshot;
import com.marketscout.extract.TierNormalizer;
import com.marketscout.fetch.FetchResult;
import com.marketscout.fetch.SafeHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ConfirmationService {

    private static final Logger log = LoggerFactory.getLogger(ConfirmationService.class);

    private final SafeHttpClient safeHttpClient;
    private final ContentPipeline contentPipeline;
    private final ChangeEventRepository changeEventRepository;
    private final CrawlSnapshotRepository crawlSnapshotRepository;
    private final PricePointRepository pricePointRepository;
    private final AlertOutbox alertOutbox;
    private final CrawlMetrics crawlMetrics;
    private final TierNormalizer tierNormalizer;
    private final ObjectMapper objectMapper;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final com.marketscout.crawl.CrawlJobRepository crawlJobRepository;
    private final PlatformTransactionManager transactionManager;

    public ConfirmationService(
        SafeHttpClient safeHttpClient,
        ContentPipeline contentPipeline,
        ChangeEventRepository changeEventRepository,
        CrawlSnapshotRepository crawlSnapshotRepository,
        PricePointRepository pricePointRepository,
        AlertOutbox alertOutbox,
        CrawlMetrics crawlMetrics,
        TierNormalizer tierNormalizer,
        ObjectMapper objectMapper
    ) {
        this(safeHttpClient, contentPipeline, changeEventRepository, crawlSnapshotRepository,
             pricePointRepository, alertOutbox, crawlMetrics, tierNormalizer, objectMapper, null, null, null);
    }

    @Autowired
    public ConfirmationService(
        SafeHttpClient safeHttpClient,
        ContentPipeline contentPipeline,
        ChangeEventRepository changeEventRepository,
        CrawlSnapshotRepository crawlSnapshotRepository,
        PricePointRepository pricePointRepository,
        AlertOutbox alertOutbox,
        CrawlMetrics crawlMetrics,
        TierNormalizer tierNormalizer,
        @Autowired(required = false) ObjectMapper objectMapper,
        @Autowired(required = false) MonitoredUrlRepository monitoredUrlRepository,
        @Autowired(required = false) com.marketscout.crawl.CrawlJobRepository crawlJobRepository,
        @Autowired(required = false) PlatformTransactionManager transactionManager
    ) {
        this.safeHttpClient = safeHttpClient;
        this.contentPipeline = contentPipeline;
        this.changeEventRepository = changeEventRepository;
        this.crawlSnapshotRepository = crawlSnapshotRepository;
        this.pricePointRepository = pricePointRepository;
        this.alertOutbox = alertOutbox;
        this.crawlMetrics = crawlMetrics;
        this.tierNormalizer = tierNormalizer;
        this.objectMapper = objectMapper != null ? objectMapper : tools.jackson.databind.json.JsonMapper.builder().build();
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.crawlJobRepository = crawlJobRepository;
        this.transactionManager = transactionManager;
    }

    public void processConfirmation(CrawlJob job) throws Exception {
        if (job == null || job.getRelatedChangeEventId() == null) {
            log.warn("[ConfirmationService] Skipping job with no related change event: {}", job);
            return;
        }

        UUID eventId = job.getRelatedChangeEventId();
        ChangeEvent event = changeEventRepository.findById(eventId).orElse(null);
        if (event == null || !"PENDING_CONFIRMATION".equals(event.getState())) {
            log.info("[ConfirmationService] Change event {} is null or not in PENDING_CONFIRMATION state", eventId);
            return;
        }

        CrawlSnapshot pendingSnapshot = crawlSnapshotRepository.findById(event.getCurrentSnapshotId()).orElse(null);
        if (pendingSnapshot == null) {
            log.warn("[ConfirmationService] Pending snapshot {} not found for event {}", event.getCurrentSnapshotId(), eventId);
            return;
        }

        CrawlSnapshot baselineSnapshot = event.getPreviousSnapshotId() != null
            ? crawlSnapshotRepository.findById(event.getPreviousSnapshotId()).orElse(null)
            : null;

        MonitoredUrl url = (monitoredUrlRepository != null && job.getMonitoredUrlId() != null)
            ? monitoredUrlRepository.findById(job.getMonitoredUrlId()).orElse(null)
            : null;

        String targetUrl = url != null ? url.getUrl() : "https://example.com/pricing";

        // 1. Outbound network fetch OUTSIDE transaction
        FetchResult fetchResult = safeHttpClient.fetch(targetUrl);
        ProcessedContent processed = contentPipeline.process(fetchResult.body());
        String newHash = processed.hash();

        // 2. Persist in a single transaction
        runInTransaction(() -> {
            try {
                if (job != null && job.getId() != null && crawlJobRepository != null) {
                    job.setStatus("DONE");
                    job.setFinishedAt(Instant.now());
                    crawlJobRepository.saveAndFlush(job);
                }

                if (newHash.equals(pendingSnapshot.getContentHash())) {
                    // Match pending snapshot -> CONFIRMED (0 LLM calls)
                    event.setState("CONFIRMED");
                    event.setConfirmedAt(Instant.now());
                    changeEventRepository.save(event);

                    PricingSnapshot snapshot = objectMapper.readValue(pendingSnapshot.getExtractedData(), PricingSnapshot.class);
                    NormalizedSnapshot normalized = tierNormalizer.normalize(snapshot);

                    List<PricePoint> pricePoints = new ArrayList<>();
                    if (normalized != null && normalized.tiers() != null) {
                        for (NormalizedTier tier : normalized.tiers()) {
                            PricePoint pp = new PricePoint();
                            pp.setSnapshotId(pendingSnapshot.getId());
                            pp.setMonitoredUrlId(event.getMonitoredUrlId());
                            pp.setWorkspaceId(event.getWorkspaceId());
                            pp.setTierKey(tier.tierKey());
                            pp.setTierName(tier.rawTier().name());
                            pp.setTierRank((short) (tier.tierRank() != null ? tier.tierRank() : 0));
                            pp.setMonthlyPrice(tier.rawTier().monthlyPrice());
                            pp.setAnnualMonthlyPrice(tier.rawTier().annualMonthlyPrice());
                            pp.setCurrency(snapshot.currency());
                            pp.setPricingModel(tier.rawTier().pricingModel() != null ? tier.rawTier().pricingModel().name() : "FLAT");
                            pp.setPriceText(tier.rawTier().priceText());
                            pp.setRecordedAt(Instant.now());
                            pricePoints.add(pp);
                        }
                    }
                    pricePointRepository.saveAll(pricePoints);

                    if (url != null && monitoredUrlRepository != null) {
                        url.setBaselineSnapshotId(pendingSnapshot.getId());
                        url.setLatestSnapshotId(pendingSnapshot.getId());
                        url.setLastContentHash(pendingSnapshot.getContentHash());
                        url.setStatus("SUCCESS");
                        monitoredUrlRepository.save(url);
                    }

                    alertOutbox.enqueue(event);
                    crawlMetrics.incrementSuccess();
                    log.info("[ConfirmationService] Confirmed change event {}", event.getId());

                } else if (baselineSnapshot != null && newHash.equals(baselineSnapshot.getContentHash())) {
                    // Reverted back to baseline -> DISCARDED
                    event.setState("DISCARDED");
                    changeEventRepository.save(event);

                    if (url != null && monitoredUrlRepository != null) {
                        url.setStatus("UNCHANGED");
                        url.setLastContentHash(baselineSnapshot.getContentHash());
                        monitoredUrlRepository.save(url);
                    }

                    crawlMetrics.incrementUnchanged();
                    log.info("[ConfirmationService] Change event {} discarded (reverted to baseline)", event.getId());

                } else {
                    // Third hash -> discard pending and evaluate as fresh change
                    event.setState("DISCARDED");
                    changeEventRepository.save(event);

                    if (url != null && monitoredUrlRepository != null) {
                        url.setStatus("PENDING");
                        monitoredUrlRepository.save(url);
                    }

                    crawlMetrics.incrementUnchanged();
                    log.info("[ConfirmationService] Change event {} discarded due to third hash mismatch", event.getId());
                }
            } catch (Exception e) {
                throw new RuntimeException("Failed to persist confirmation outcome: " + e.getMessage(), e);
            }
        });
    }

    private void runInTransaction(Runnable action) {
        if (transactionManager != null) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> action.run());
        } else {
            action.run();
        }
    }
}
