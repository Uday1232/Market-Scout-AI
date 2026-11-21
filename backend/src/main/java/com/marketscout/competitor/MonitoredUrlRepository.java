package com.marketscout.competitor;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MonitoredUrlRepository extends JpaRepository<MonitoredUrl, UUID> {
    Optional<MonitoredUrl> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<MonitoredUrl> findAllByWorkspaceId(UUID workspaceId);
    List<MonitoredUrl> findAllByCompetitorIdAndWorkspaceId(UUID competitorId, UUID workspaceId);
    Optional<MonitoredUrl> findByCompetitorIdAndUrl(UUID competitorId, String url);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
    long countByWorkspaceId(UUID workspaceId);
}
