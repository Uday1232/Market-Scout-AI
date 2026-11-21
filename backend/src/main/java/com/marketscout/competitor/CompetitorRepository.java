package com.marketscout.competitor;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CompetitorRepository extends JpaRepository<Competitor, UUID> {
    Optional<Competitor> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
    List<Competitor> findAllByWorkspaceId(UUID workspaceId);
    Optional<Competitor> findByWorkspaceIdAndDomain(UUID workspaceId, String domain);
    boolean existsByIdAndWorkspaceId(UUID id, UUID workspaceId);
    void deleteByIdAndWorkspaceId(UUID id, UUID workspaceId);
    long countByWorkspaceId(UUID workspaceId);
}
