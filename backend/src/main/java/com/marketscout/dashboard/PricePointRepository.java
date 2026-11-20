package com.marketscout.dashboard;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PricePointRepository extends JpaRepository<PricePoint, UUID> {
    Optional<PricePoint> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<PricePoint> findAllByWorkspaceId(UUID workspaceId);
    List<PricePoint> findAllByMonitoredUrlIdAndWorkspaceId(UUID monitoredUrlId, UUID workspaceId);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
