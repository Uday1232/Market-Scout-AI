package com.marketscout.crawl;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CrawlJobRepository extends JpaRepository<CrawlJob, UUID> {
    Optional<CrawlJob> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<CrawlJob> findAllByWorkspaceId(UUID workspaceId);
    List<CrawlJob> findAllByMonitoredUrlIdAndWorkspaceId(UUID monitoredUrlId, UUID workspaceId);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
