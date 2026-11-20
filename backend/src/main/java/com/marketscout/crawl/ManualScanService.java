package com.marketscout.crawl;

import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class ManualScanService {

    private static final Duration COOLDOWN = Duration.ofSeconds(60);

    private final JobRepository jobRepository;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final UsageService usageService;
    private final Clock clock;

    public ManualScanService(
        JobRepository jobRepository,
        MonitoredUrlRepository monitoredUrlRepository,
        UsageService usageService,
        Clock clock
    ) {
        this.jobRepository = jobRepository;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.usageService = usageService;
        this.clock = clock;
    }

    @Transactional
    public CrawlJob triggerScan(UUID monitoredUrlId, UUID workspaceId, UUID requestedBy) {
        Instant now = clock.instant();

        // 1. If an active job (QUEUED or RUNNING) already exists for this URL, return it idempotently
        Optional<CrawlJob> activeJob = jobRepository.findActiveJobForUrl(monitoredUrlId);
        if (activeJob.isPresent()) {
            return activeJob.get();
        }

        // 2. Validate URL exists in workspace
        MonitoredUrl url = monitoredUrlRepository.findByIdAndWorkspaceId(monitoredUrlId, workspaceId)
            .orElseThrow(() -> new IllegalArgumentException("Monitored URL not found: " + monitoredUrlId));

        // 3. Enforce 60-second cooldown from last crawl
        if (url.getLastCrawledAt() != null && url.getLastCrawledAt().isAfter(now.minus(COOLDOWN))) {
            throw new ScanCooldownException("Scan requested within 60-second cooldown period");
        }

        // 4. Enforce workspace daily scan budget
        if (!usageService.tryConsumeScan(workspaceId)) {
            throw new BudgetExceededException("Workspace daily scan limit exceeded");
        }

        // 5. Create and save MANUAL CrawlJob
        CrawlJob job = new CrawlJob();
        job.setMonitoredUrlId(monitoredUrlId);
        job.setWorkspaceId(workspaceId);
        job.setKind("MANUAL");
        job.setStatus("QUEUED");
        job.setRunAt(now);
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setRequestedBy(requestedBy);

        return jobRepository.save(job);
    }
}
