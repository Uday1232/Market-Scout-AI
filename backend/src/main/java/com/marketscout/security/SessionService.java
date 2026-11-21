package com.marketscout.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    private static final Duration SLIDING_EXPIRY = Duration.ofHours(12);
    private static final Duration ABSOLUTE_EXPIRY = Duration.ofDays(7);

    private final SessionRepository sessionRepository;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public SessionService(SessionRepository sessionRepository, Clock clock) {
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    @Transactional
    public String createSession(UUID userId, String ip, String userAgent) {
        byte[] tokenBytes = new byte[32];
        secureRandom.nextBytes(tokenBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        String tokenHash = hashToken(rawToken);
        Instant now = clock.instant();

        Session session = new Session();
        session.setUserId(userId);
        session.setTokenHash(tokenHash);
        session.setCreatedAt(now);
        session.setLastSeenAt(now);
        session.setExpiresAt(now.plus(SLIDING_EXPIRY));
        session.setAbsoluteExpiresAt(now.plus(ABSOLUTE_EXPIRY));
        session.setIp(ip);
        session.setUserAgent(userAgent != null && userAgent.length() > 200 ? userAgent.substring(0, 200) : userAgent);

        sessionRepository.save(session);
        return rawToken;
    }

    @Transactional
    public Optional<Session> validateSession(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }

        String tokenHash = hashToken(rawToken);
        Optional<Session> optionalSession = sessionRepository.findByTokenHash(tokenHash);
        if (optionalSession.isEmpty()) {
            return Optional.empty();
        }

        Session session = optionalSession.get();
        Instant now = clock.instant();

        if (now.isAfter(session.getExpiresAt()) || now.isAfter(session.getAbsoluteExpiresAt())) {
            sessionRepository.delete(session);
            return Optional.empty();
        }

        Instant candidateSliding = now.plus(SLIDING_EXPIRY);
        Instant newExpiresAt = candidateSliding.isBefore(session.getAbsoluteExpiresAt())
                ? candidateSliding
                : session.getAbsoluteExpiresAt();

        session.setExpiresAt(newExpiresAt);
        session.setLastSeenAt(now);
        return Optional.of(sessionRepository.save(session));
    }

    @Transactional
    public void revokeSession(String rawToken) {
        if (rawToken != null && !rawToken.isBlank()) {
            sessionRepository.deleteByTokenHash(hashToken(rawToken));
        }
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        sessionRepository.deleteAllByUserId(userId);
    }

    @Transactional
    public void revokeOtherSessions(UUID userId, String currentRawToken) {
        String currentHash = hashToken(currentRawToken);
        sessionRepository.deleteAllByUserIdAndTokenHashNot(userId, currentHash);
    }

    @Scheduled(fixedRate = 3600000)
    @Transactional
    public int cleanupExpiredSessions() {
        Instant now = clock.instant();
        int deleted = sessionRepository.deleteExpiredSessions(now);
        if (deleted > 0) {
            log.info("Cleaned up {} expired sessions at {}", deleted, now);
        }
        return deleted;
    }

    public static String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
