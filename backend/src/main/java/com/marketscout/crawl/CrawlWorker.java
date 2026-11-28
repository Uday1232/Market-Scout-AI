package com.marketscout.crawl;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;

@Component
public class CrawlWorker {

    private static final Logger log = LoggerFactory.getLogger(CrawlWorker.class);

    private static final Set<String> NON_RETRYABLE_ERRORS = Set.of(
        "BLOCKED_BY_WAF",
        "DISALLOWED_BY_ROBOTS",
        "URL_BLOCKED",
        "BUDGET_EXCEEDED"
    );

    private final JobRepository jobRepository;
    private final JobExecutor jobExecutor;

    @Value("${app.crawl.workers:2}")
    private int workers;

    @Value("${app.crawl.instance-id:instance-1}")
    private String instanceId;

    @Value("${app.crawl.poll-interval-ms:2000}")
    private long pollIntervalMs;

    private ExecutorService executorService;
    private volatile boolean running = false;

    public CrawlWorker(
        JobRepository jobRepository,
        @Autowired(required = false) JobExecutor jobExecutor
    ) {
        this.jobRepository = jobRepository;
        this.jobExecutor = jobExecutor != null ? jobExecutor : (job -> {});
    }

    @PostConstruct
    public void start() {
        if (workers <= 0) {
            return;
        }
        running = true;
        executorService = Executors.newVirtualThreadPerTaskExecutor();
        for (int i = 0; i < workers; i++) {
            final String workerId = instanceId + "-worker-" + i;
            executorService.submit(() -> runWorkerLoop(workerId));
        }
        log.info("[CrawlWorker] Started {} virtual-thread workers (instance: {})", workers, instanceId);
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (executorService != null) {
            executorService.shutdownNow();
        }
    }

    private void runWorkerLoop(String workerId) {
        while (running) {
            try {
                boolean processed = runOnce(workerId);
                if (!processed) {
                    long jitter = ThreadLocalRandom.current().nextLong(500);
                    Thread.sleep(pollIntervalMs + jitter);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("[CrawlWorker] Unexpected error in worker loop: {}", e.getMessage(), e);
            }
        }
    }

    public boolean runOnce(String workerId) {
        Optional<CrawlJob> claimed = jobRepository.claimNextJob(workerId, Instant.now());
        if (claimed.isEmpty()) {
            return false;
        }

        CrawlJob job = claimed.get();
        processJob(job);
        return true;
    }

    public void processJob(CrawlJob job) {
        try {
            jobExecutor.execute(job);
            job.setStatus("DONE");
            job.setFinishedAt(Instant.now());
            jobRepository.save(job);
        } catch (Exception e) {
            handleFailure(job, e);
            jobRepository.save(job);
        }
    }

    private void handleFailure(CrawlJob job, Exception e) {
        log.error("[CrawlWorker] Job {} failed with exception: {}", job.getId(), e.getMessage(), e);
        String errorCode = extractErrorCode(e);
        log.warn("[CrawlWorker] Job {} failed with error code: {}", job.getId(), errorCode);

        if (NON_RETRYABLE_ERRORS.contains(errorCode)) {
            job.setStatus("FAILED");
            job.setFinishedAt(Instant.now());
            job.setLastErrorCode(errorCode);
            return;
        }

        // Retryable error: backoff 1 min, 4 min, 15 min
        if (job.getAttempts() < job.getMaxAttempts()) {
            int backoffMinutes = calculateBackoffMinutes(job.getAttempts());
            job.setStatus("QUEUED");
            job.setLockedBy(null);
            job.setLockedAt(null);
            job.setLastErrorCode(errorCode);
            job.setRunAt(Instant.now().plus(Duration.ofMinutes(backoffMinutes)));
        } else {
            job.setStatus("FAILED");
            job.setFinishedAt(Instant.now());
            job.setLastErrorCode(errorCode);
        }
    }

    private int calculateBackoffMinutes(int attempts) {
        return switch (attempts) {
            case 1 -> 1;
            case 2 -> 4;
            default -> 15;
        };
    }

    private String extractErrorCode(Exception e) {
        if (e instanceof CrawlException ce) {
            return ce.getErrorCode();
        }
        String msg = e.getMessage();
        if (msg != null) {
            for (String code : NON_RETRYABLE_ERRORS) {
                if (msg.contains(code)) {
                    return code;
                }
            }
            if (msg.contains("FETCH_FAILED")) {
                return "FETCH_FAILED";
            }
            if (msg.contains("EXTRACTION_FAILED")) {
                return "EXTRACTION_FAILED";
            }
        }
        return "INTERNAL_ERROR";
    }
}
