package com.marketscout.crawl;

import com.marketscout.competitor.MonitoredUrl;
import com.marketscout.competitor.MonitoredUrlRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class DueUrlScheduler {

    private static final Logger log = LoggerFactory.getLogger(DueUrlScheduler.class);

    private final MonitoredUrlRepository monitoredUrlRepository;
    private final JdbcTemplate jdbcTemplate;

    public DueUrlScheduler(
        MonitoredUrlRepository monitoredUrlRepository,
        JdbcTemplate jdbcTemplate
    ) {
        this.monitoredUrlRepository = monitoredUrlRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public int scheduleDueUrls(Instant now) {
        List<MonitoredUrl> dueUrls = monitoredUrlRepository.findAll().stream()
            .filter(MonitoredUrl::isActive)
            .filter(u -> "DAILY".equals(u.getScanFrequency()) || "WEEKLY".equals(u.getScanFrequency()))
            .filter(u -> u.getNextScanAt() == null || !u.getNextScanAt().isAfter(now))
            .toList();

        if (dueUrls.isEmpty()) {
            return 0;
        }

        String insertSql = """
            INSERT INTO crawl_jobs (
                id, monitored_url_id, workspace_id, kind, status, run_at, attempts, max_attempts, created_at
            ) VALUES (?, ?, ?, 'SCHEDULED', 'QUEUED', ?, 0, 3, ?)
            ON CONFLICT (monitored_url_id) WHERE status IN ('QUEUED', 'RUNNING') DO NOTHING
            """;

        int scheduledCount = 0;

        for (MonitoredUrl url : dueUrls) {
            UUID jobId = UUID.randomUUID();
            int rows = jdbcTemplate.update(
                insertSql,
                jobId,
                url.getId(),
                url.getWorkspaceId(),
                Timestamp.from(now),
                Timestamp.from(now)
            );

            if (rows > 0) {
                scheduledCount++;
            }

            // Advance next_scan_at: DAILY +24h, WEEKLY +7d, plus random jitter (0 to 10 min)
            Duration baseDuration = "WEEKLY".equals(url.getScanFrequency())
                ? Duration.ofDays(7)
                : Duration.ofHours(24);
            long jitterSeconds = ThreadLocalRandom.current().nextLong(600); // up to 10 min
            Instant nextScan = now.plus(baseDuration).plusSeconds(jitterSeconds);

            url.setNextScanAt(nextScan);
            monitoredUrlRepository.save(url);
        }

        log.info("[DueUrlScheduler] Scheduled {} jobs for {} due URLs at {}", scheduledCount, dueUrls.size(), now);
        return scheduledCount;
    }

    @Scheduled(fixedDelayString = "${app.crawl.schedule-interval-ms:60000}")
    public void scheduleDueUrls() {
        scheduleDueUrls(Instant.now());
    }
}
