package com.marketscout.crawl;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CrawlSnapshotRepository extends JpaRepository<CrawlSnapshot, UUID> {
    Optional<CrawlSnapshot> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<CrawlSnapshot> findAllByWorkspaceId(UUID workspaceId);
    List<CrawlSnapshot> findAllByMonitoredUrlIdAndWorkspaceIdOrderByCrawledAtDesc(UUID monitoredUrlId, UUID workspaceId);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
