package com.marketscout.security;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SessionRepository extends JpaRepository<Session, UUID> {
    Optional<Session> findByTokenHash(String tokenHash);
    List<Session> findAllByUserId(UUID userId);
    void deleteAllByUserId(UUID userId);
    void deleteByTokenHash(String tokenHash);
    void deleteAllByUserIdAndTokenHashNot(UUID userId, String tokenHash);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("DELETE FROM Session s WHERE s.expiresAt < :now OR s.absoluteExpiresAt < :now")
    int deleteExpiredSessions(@org.springframework.data.repository.query.Param("now") java.time.Instant now);
}
