package com.marketscout.crawl;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JobRepository {

    @PersistenceContext
    private EntityManager entityManager;

    private final JdbcTemplate jdbcTemplate;

    public JobRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public Optional<CrawlJob> claimNextJob(String instanceId, Instant now) {
        String selectSql = """
            SELECT id FROM crawl_jobs
            WHERE status = 'QUEUED' AND run_at <= ?
            ORDER BY run_at ASC
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """;

        List<UUID> ids = jdbcTemplate.query(
            selectSql,
            (rs, rowNum) -> rs.getObject(1, UUID.class),
            Timestamp.from(now)
        );

        if (ids.isEmpty()) {
            return Optional.empty();
        }

        UUID id = ids.get(0);
        CrawlJob job = entityManager.find(CrawlJob.class, id);
        if (job == null || !"QUEUED".equals(job.getStatus())) {
            return Optional.empty();
        }

        job.setStatus("RUNNING");
        job.setLockedBy(instanceId);
        job.setLockedAt(now);
        job.setAttempts(job.getAttempts() + 1);
        entityManager.flush();

        return Optional.of(job);
    }

    @Transactional
    public CrawlJob save(CrawlJob job) {
        if (job.getId() == null) {
            entityManager.persist(job);
            entityManager.flush();
            return job;
        } else {
            CrawlJob merged = entityManager.merge(job);
            entityManager.flush();
            return merged;
        }
    }

    public Optional<CrawlJob> findById(UUID id) {
        return Optional.ofNullable(entityManager.find(CrawlJob.class, id));
    }

    public Optional<CrawlJob> findActiveJobForUrl(UUID monitoredUrlId) {
        String query = """
            SELECT j FROM CrawlJob j
            WHERE j.monitoredUrlId = :urlId AND j.status IN ('QUEUED', 'RUNNING')
            """;
        List<CrawlJob> list = entityManager.createQuery(query, CrawlJob.class)
            .setParameter("urlId", monitoredUrlId)
            .setMaxResults(1)
            .getResultList();
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public List<CrawlJob> findStuckRunningJobs(Instant threshold) {
        String query = """
            SELECT j FROM CrawlJob j
            WHERE j.status = 'RUNNING' AND j.lockedAt < :threshold
            """;
        return entityManager.createQuery(query, CrawlJob.class)
            .setParameter("threshold", threshold)
            .getResultList();
    }
}
