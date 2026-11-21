package com.marketscout.alert;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AlertChannelRepository extends JpaRepository<AlertChannel, UUID> {
    Optional<AlertChannel> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<AlertChannel> findAllByWorkspaceId(UUID workspaceId);
    long countByWorkspaceId(UUID workspaceId);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
