package com.marketscout.common.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuditLoggerTest {

    @Test
    @DisplayName("ClientIpResolver uses direct peer IP when not behind trusted proxy")
    void usesDirectPeerWhenUntrusted() {
        ClientIpResolver resolver = new ClientIpResolver("127.0.0.1,::1");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.195");
        request.addHeader("X-Forwarded-For", "198.51.100.5");

        String resolved = resolver.resolveClientIp(request);
        assertThat(resolved).isEqualTo("203.0.113.195");
    }

    @Test
    @DisplayName("ClientIpResolver uses X-Forwarded-For when direct peer is trusted reverse proxy")
    void usesForwardedWhenTrustedPeer() {
        ClientIpResolver resolver = new ClientIpResolver("127.0.0.1,::1");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "198.51.100.5, 10.0.0.1");

        String resolved = resolver.resolveClientIp(request);
        assertThat(resolved).isEqualTo("198.51.100.5");
    }

    @Test
    @DisplayName("ClientIpResolver uses X-Forwarded-For when direct peer matches trusted CIDR subnet")
    void usesForwardedWhenTrustedSubnet() {
        ClientIpResolver resolver = new ClientIpResolver("172.28.0.0/24,127.0.0.1");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.28.0.2");
        request.addHeader("X-Forwarded-For", "198.51.100.55");

        String resolved = resolver.resolveClientIp(request);
        assertThat(resolved).isEqualTo("198.51.100.55");
    }

    @Test
    @DisplayName("AuditLogger strips sensitive keys before writing JSON details")
    void stripsSensitiveKeysFromAuditDetails() {
        AuditLogRepository repository = mock(AuditLogRepository.class);
        Clock clock = Clock.fixed(Instant.parse("2026-11-20T10:00:00Z"), ZoneId.of("UTC"));
        ObjectMapper objectMapper = new ObjectMapper();

        AuditLogger auditLogger = new AuditLogger(repository, clock, objectMapper);

        UUID workspaceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Map<String, Object> details = Map.of(
                "email", "user@example.com",
                "password", "RawSecretPassword123!",
                "token", "secret-token-abc",
                "role", "ADMIN"
        );

        auditLogger.log(workspaceId, userId, "LOGIN_SUCCESS", "USER", userId.toString(), "127.0.0.1", details);

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).save(captor.capture());

        AuditLog saved = captor.getValue();
        assertThat(saved.getWorkspaceId()).isEqualTo(workspaceId);
        assertThat(saved.getUserId()).isEqualTo(userId);
        assertThat(saved.getAction()).isEqualTo("LOGIN_SUCCESS");
        assertThat(saved.getDetails()).contains("user@example.com");
        assertThat(saved.getDetails()).contains("ADMIN");
        assertThat(saved.getDetails()).doesNotContain("RawSecretPassword123!");
        assertThat(saved.getDetails()).doesNotContain("secret-token-abc");
    }
}
