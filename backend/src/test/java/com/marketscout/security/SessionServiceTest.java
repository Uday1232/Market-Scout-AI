package com.marketscout.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SessionServiceTest {

    private SessionRepository sessionRepository;
    private MutableClock clock;
    private SessionService sessionService;

    private static class MutableClock extends Clock {
        private Instant currentInstant;
        private final ZoneId zone;

        MutableClock(Instant start, ZoneId zone) {
            this.currentInstant = start;
            this.zone = zone;
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new MutableClock(currentInstant, zone); }
        @Override public Instant instant() { return currentInstant; }
        void advance(Duration duration) { currentInstant = currentInstant.plus(duration); }
    }

    @BeforeEach
    void setUp() {
        sessionRepository = mock(SessionRepository.class);
        clock = new MutableClock(Instant.parse("2026-11-20T10:00:00Z"), ZoneId.of("UTC"));
        sessionService = new SessionService(sessionRepository, clock);
    }

    @Test
    @DisplayName("Generates 32-byte base64url token and stores SHA-256 hash in database")
    void createsOpaqueSession() {
        UUID userId = UUID.randomUUID();
        when(sessionRepository.save(any(Session.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String rawToken = sessionService.createSession(userId, "127.0.0.1", "Mozilla/5.0");

        assertThat(rawToken).isNotBlank();
        assertThat(rawToken.length()).isGreaterThanOrEqualTo(43); // 32 bytes base64url is 43 chars

        ArgumentCaptor<Session> captor = ArgumentCaptor.forClass(Session.class);
        verify(sessionRepository).save(captor.capture());

        Session saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(userId);
        assertThat(saved.getTokenHash()).isNotEqualTo(rawToken);
        assertThat(saved.getTokenHash()).hasSize(64); // SHA-256 hex string
        assertThat(saved.getExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofHours(12)));
        assertThat(saved.getAbsoluteExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofDays(7)));
    }

    @Test
    @DisplayName("Validates session and slides expiry by 12 hours capped at absolute expiry")
    void validatesSessionWithSlidingExpiry() {
        UUID userId = UUID.randomUUID();
        when(sessionRepository.save(any(Session.class))).thenAnswer(invocation -> invocation.getArgument(0));

        String rawToken = sessionService.createSession(userId, "127.0.0.1", "Mozilla/5.0");
        String hash = SessionService.hashToken(rawToken);

        Session session = new Session();
        session.setUserId(userId);
        session.setTokenHash(hash);
        session.setCreatedAt(clock.instant());
        session.setLastSeenAt(clock.instant());
        session.setExpiresAt(clock.instant().plus(Duration.ofHours(12)));
        session.setAbsoluteExpiresAt(clock.instant().plus(Duration.ofDays(7)));

        when(sessionRepository.findByTokenHash(hash)).thenReturn(Optional.of(session));

        // Advance 2 hours
        clock.advance(Duration.ofHours(2));

        Optional<Session> validated = sessionService.validateSession(rawToken);
        assertThat(validated).isPresent();
        assertThat(validated.get().getExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofHours(12)));

        // Advance near absolute expiry: now is at 6 days 20 hours (4 hours before absolute expiry).
        // Ensure sliding session has not yet expired by setting expiresAt to now + 2h
        clock.advance(Duration.ofDays(6).plus(Duration.ofHours(18)));
        session.setExpiresAt(clock.instant().plus(Duration.ofHours(2)));

        Optional<Session> validatedNearAbsolute = sessionService.validateSession(rawToken);
        assertThat(validatedNearAbsolute).isPresent();
        // Candidate sliding expiry is now + 12h = 7 days 8 hours.
        // Should cap at absoluteExpiresAt (7 days), not exceed it!
        assertThat(validatedNearAbsolute.get().getExpiresAt()).isEqualTo(session.getAbsoluteExpiresAt());
    }

    @Test
    @DisplayName("Expired session is rejected and deleted from database")
    void expiredSessionDeleted() {
        UUID userId = UUID.randomUUID();
        String rawToken = "sample-token";
        String hash = SessionService.hashToken(rawToken);

        Session session = new Session();
        session.setUserId(userId);
        session.setTokenHash(hash);
        session.setExpiresAt(clock.instant().minus(Duration.ofMinutes(1)));
        session.setAbsoluteExpiresAt(clock.instant().plus(Duration.ofDays(7)));

        when(sessionRepository.findByTokenHash(hash)).thenReturn(Optional.of(session));

        Optional<Session> result = sessionService.validateSession(rawToken);
        assertThat(result).isEmpty();
        verify(sessionRepository).delete(session);
    }

    @Test
    @DisplayName("Revokes session by raw token")
    void revokesSession() {
        String rawToken = "sample-token-to-revoke";
        String hash = SessionService.hashToken(rawToken);

        sessionService.revokeSession(rawToken);
        verify(sessionRepository).deleteByTokenHash(hash);
    }

    @Test
    @DisplayName("Revokes other sessions for user while keeping current token active")
    void revokesOtherSessions() {
        UUID userId = UUID.randomUUID();
        String currentToken = "current-token";
        String currentHash = SessionService.hashToken(currentToken);

        sessionService.revokeOtherSessions(userId, currentToken);
        verify(sessionRepository).deleteAllByUserIdAndTokenHashNot(userId, currentHash);
    }

    @Test
    @DisplayName("Cleans up expired sessions via scheduled sweep")
    void cleansUpExpiredSessions() {
        when(sessionRepository.deleteExpiredSessions(clock.instant())).thenReturn(5);

        int count = sessionService.cleanupExpiredSessions();
        assertThat(count).isEqualTo(5);
        verify(sessionRepository).deleteExpiredSessions(clock.instant());
    }
}
