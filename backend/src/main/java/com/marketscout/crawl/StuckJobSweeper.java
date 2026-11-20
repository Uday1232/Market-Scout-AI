package com.marketscout.crawl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public class StuckJobSweeper {

    private static final Logger log = LoggerFactory.getLogger(StuckJobSweeper.class);

    private final JobRepository jobRepository;

    public StuckJobSweeper(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Transactional
    public int sweep(Instant now, Duration threshold) {
        Instant cutoff = now.minus(threshold);
        List<CrawlJob> stuckJobs = jobRepository.findStuckRunningJobs(cutoff);

        int count = 0;
        for (CrawlJob job : stuckJobs) {
            if (job.getAttempts() < job.getMaxAttempts()) {
                job.setStatus("QUEUED");
                job.setLockedBy(null);
                job.setLockedAt(null);
                log.info("[StuckJobSweeper] Recovered stuck job {} (attempts: {}) back to QUEUED",
                    job.getId(), job.getAttempts());
            } else {
                job.setStatus("FAILED");
                job.setFinishedAt(now);
                job.setLastErrorCode("JOB_TIMEOUT_EXHAUSTED");
                log.warn("[StuckJobSweeper] Stuck job {} exceeded max attempts ({}), marked FAILED",
                    job.getId(), job.getMaxAttempts());
            }
            jobRepository.save(job);
            count++;
        }
        return count;
    }

    @Scheduled(fixedDelayString = "${app.crawl.sweep-interval-ms:60000}")
    public void sweep() {
        sweep(Instant.now(), Duration.ofMinutes(10));
    }
}
