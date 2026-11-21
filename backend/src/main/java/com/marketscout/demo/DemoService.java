package com.marketscout.demo;

import com.marketscout.common.audit.AuditLogger;
import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import com.marketscout.crawl.BudgetExceededException;
import com.marketscout.crawl.CrawlJob;
import com.marketscout.crawl.CrawlJobRepository;
import com.marketscout.crawl.JobRepository;
import com.marketscout.crawl.UsageService;
import com.marketscout.fetch.SafeHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class DemoService {

    private static final Logger log = LoggerFactory.getLogger(DemoService.class);
    private static final Set<String> ALLOWED_STEPS = Set.of("reset", "price-drop", "add-feature", "remove-feature");

    private final DemoScenarioRateLimiter rateLimiter;
    private final UsageService usageService;
    private final SafeHttpClient safeHttpClient;
    private final MonitoredUrlRepository monitoredUrlRepository;
    private final CrawlJobRepository crawlJobRepository;
    private final JobRepository jobRepository;
    private final AuditLogger auditLogger;
    private final Clock clock;
    private final String mockBaseUrl;
    private final String mockToggleToken;

    public DemoService(
            DemoScenarioRateLimiter rateLimiter,
            UsageService usageService,
            SafeHttpClient safeHttpClient,
            MonitoredUrlRepository monitoredUrlRepository,
            CrawlJobRepository crawlJobRepository,
            JobRepository jobRepository,
            AuditLogger auditLogger,
            Clock clock,
            @Value("${app.mock.base-url:http://localhost:4000}") String mockBaseUrl,
            @Value("${app.mock.toggle-token:change-me}") String mockToggleToken
    ) {
        this.rateLimiter = rateLimiter;
        this.usageService = usageService;
        this.safeHttpClient = safeHttpClient;
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.crawlJobRepository = crawlJobRepository;
        this.jobRepository = jobRepository;
        this.auditLogger = auditLogger;
        this.clock = clock;
        this.mockBaseUrl = mockBaseUrl;
        this.mockToggleToken = mockToggleToken;
    }

    @Transactional
    public DemoScenarioResponse triggerScenario(UUID workspaceId, String step, UUID userId, String ip) {
        String normalizedStep = step != null ? step.toLowerCase().trim() : "";
        if (!ALLOWED_STEPS.contains(normalizedStep)) {
            throw new IllegalArgumentException("Unknown scenario step: " + step + ". Allowed steps: " + ALLOWED_STEPS);
        }

        // 1. Bucket4j rate limit (5 per 10 minutes)
        rateLimiter.checkRateLimit();

        // 2. Demo workspace LLM budget check
        if (!usageService.hasAvailableLlmBudget(workspaceId)) {
            throw new BudgetExceededException("Demo workspace daily AI extraction limit has been reached. Please check back tomorrow!");
        }

        // 3. Call mock competitor control endpoint via SafeHttpClient
        String controlUrl = mockBaseUrl.replaceAll("/$", "") + "/__control/scenario";
        try {
            Map<String, String> headers = Map.of("X-Mock-Token", mockToggleToken);
            safeHttpClient.postControlJson(controlUrl, "{\"step\":\"" + normalizedStep + "\"}", headers);
        } catch (Exception e) {
            log.warn("[DemoService] Failed to notify mock control endpoint at {}: {}", controlUrl, e.getMessage());
        }

        // 4. Find mock competitor URL in the demo workspace
        String mockPrefix = mockBaseUrl.replaceAll("/$", "");
        MonitoredUrl mockUrl = monitoredUrlRepository.findAllByWorkspaceId(workspaceId).stream()
                .filter(u -> u.getUrl().startsWith(mockPrefix) || u.getUrl().contains("/pricing"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Mock competitor URL not found in demo workspace"));

        // 5. If an active job already exists, return it
        Optional<CrawlJob> activeJob = jobRepository.findActiveJobForUrl(mockUrl.getId());
        if (activeJob.isPresent()) {
            return new DemoScenarioResponse(
                    activeJob.get().getId(),
                    normalizedStep,
                    activeJob.get().getStatus(),
                    "Scenario triggered; scan already active"
            );
        }

        // 6. Enqueue MANUAL scan bypassing the 60-second cooldown
        CrawlJob job = new CrawlJob();
        job.setWorkspaceId(workspaceId);
        job.setMonitoredUrlId(mockUrl.getId());
        job.setKind("MANUAL");
        job.setStatus("QUEUED");
        job.setRunAt(clock.instant());
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setRequestedBy(userId);
        job = crawlJobRepository.save(job);

        auditLogger.log(workspaceId, userId, "DEMO_SCENARIO", "JOB", job.getId().toString(), ip, Map.of("step", normalizedStep));

        return new DemoScenarioResponse(
                job.getId(),
                normalizedStep,
                "QUEUED",
                "Scenario successfully triggered and scan job enqueued"
        );
    }
}
