package com.marketscout.crawl;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UsageDailyRepository extends JpaRepository<UsageDaily, UsageDailyId> {
    Optional<UsageDaily> findByIdWorkspaceIdAndIdDay(UUID workspaceId, LocalDate day);
    List<UsageDaily> findAllByIdWorkspaceId(UUID workspaceId);
}
