package com.marketscout.change;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ChangeEventRepository extends JpaRepository<ChangeEvent, UUID> {
    Optional<ChangeEvent> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<ChangeEvent> findAllByWorkspaceId(UUID workspaceId);
    List<ChangeEvent> findAllByMonitoredUrlIdAndWorkspaceId(UUID monitoredUrlId, UUID workspaceId);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
