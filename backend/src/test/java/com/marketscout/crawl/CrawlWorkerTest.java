package com.marketscout.crawl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CrawlWorkerTest {

    @Mock
    private JobRepository jobRepository;

    @Mock
    private JobExecutor jobExecutor;

    private CrawlWorker worker;

    @BeforeEach
    void setUp() {
        worker = new CrawlWorker(jobRepository, jobExecutor);
    }

    @Test
    @DisplayName("Worker claims job, executes handler, and marks DONE")
    void workerExecutesJobAndMarksDone() throws Exception {
        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        job.setStatus("RUNNING");
        job.setAttempts(1);
        job.setMaxAttempts(3);

        when(jobRepository.claimNextJob(eq("instance-1"), any(Instant.class))).thenReturn(Optional.of(job));
        when(jobRepository.save(any(CrawlJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        boolean processed = worker.runOnce("instance-1");

        assertThat(processed).isTrue();
        verify(jobExecutor).execute(job);
        assertThat(job.getStatus()).isEqualTo("DONE");
        assertThat(job.getFinishedAt()).isNotNull();
        verify(jobRepository).save(job);
    }

    @Test
    @DisplayName("Transient error triggers retry backoff (1 min, 4 min, 15 min)")
    void transientErrorTriggersBackoff() throws Exception {
        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        job.setStatus("RUNNING");
        job.setAttempts(1); // attempt 1 failed -> backoff 1 min
        job.setMaxAttempts(3);

        doThrow(new RuntimeException("FETCH_FAILED")).when(jobExecutor).execute(job);
        when(jobRepository.save(any(CrawlJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Instant before = Instant.now();
        worker.processJob(job);

        assertThat(job.getStatus()).isEqualTo("QUEUED");
        assertThat(job.getLastErrorCode()).isEqualTo("FETCH_FAILED");
        assertThat(job.getLockedBy()).isNull();
        assertThat(job.getLockedAt()).isNull();
        assertThat(job.getRunAt()).isAfterOrEqualTo(before.plus(Duration.ofSeconds(55)));
        assertThat(job.getRunAt()).isBeforeOrEqualTo(before.plus(Duration.ofSeconds(65)));

        // Attempt 2 failed -> backoff 4 min
        job.setAttempts(2);
        worker.processJob(job);
        assertThat(job.getStatus()).isEqualTo("QUEUED");
        assertThat(job.getRunAt()).isAfterOrEqualTo(before.plus(Duration.ofMinutes(3).plusSeconds(55)));

        // Attempt 3 failed -> attempts == max_attempts -> FAILED
        job.setAttempts(3);
        worker.processJob(job);
        assertThat(job.getStatus()).isEqualTo("FAILED");
        assertThat(job.getFinishedAt()).isNotNull();
    }

    @Test
    @DisplayName("Permanent non-retryable errors terminate as FAILED with zero retries")
    void permanentErrorsNotRetried() throws Exception {
        String[] permanentCodes = {"BLOCKED_BY_WAF", "DISALLOWED_BY_ROBOTS", "URL_BLOCKED", "BUDGET_EXCEEDED"};

        for (String code : permanentCodes) {
            CrawlJob job = new CrawlJob();
            job.setId(UUID.randomUUID());
            job.setStatus("RUNNING");
            job.setAttempts(1);
            job.setMaxAttempts(3);

            doThrow(new RuntimeException(code)).when(jobExecutor).execute(job);
            when(jobRepository.save(any(CrawlJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

            worker.processJob(job);

            assertThat(job.getStatus())
                .as("Error code %s must fail immediately without retry", code)
                .isEqualTo("FAILED");
            assertThat(job.getLastErrorCode()).isEqualTo(code);
            assertThat(job.getFinishedAt()).isNotNull();
        }
    }

    @Test
    @DisplayName("CrawlException error code is extracted cleanly")
    void crawlExceptionCodeExtracted() throws Exception {
        CrawlJob job = new CrawlJob();
        job.setId(UUID.randomUUID());
        job.setStatus("RUNNING");
        job.setAttempts(1);
        job.setMaxAttempts(3);

        doThrow(new CrawlException("BLOCKED_BY_WAF", "Blocked")).when(jobExecutor).execute(job);
        when(jobRepository.save(any(CrawlJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        worker.processJob(job);

        assertThat(job.getStatus()).isEqualTo("FAILED");
        assertThat(job.getLastErrorCode()).isEqualTo("BLOCKED_BY_WAF");
    }

    @Test
    @DisplayName("Worker start and stop lifecycle")
    void workerStartAndStop() {
        // Start with workers=0 does nothing
        worker.start();
        worker.stop();

        // Also test runWorkerLoop exit when running is false
        boolean result = worker.runOnce("instance-1");
        assertThat(result).isFalse();
    }
}
