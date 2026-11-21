package com.marketscout.common.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AuditLogger {

    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "secret", "token", "hash", "session", "key", "authorization", "cookie"
    );

    private final AuditLogRepository auditLogRepository;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public AuditLogger(AuditLogRepository auditLogRepository, Clock clock, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(UUID workspaceId, UUID userId, String action, String targetType, String targetId, String ip, Map<String, Object> details) {
        try {
            AuditLog auditLog = new AuditLog();
            auditLog.setWorkspaceId(workspaceId);
            auditLog.setUserId(userId);
            auditLog.setAction(action);
            auditLog.setTargetType(targetType);
            auditLog.setTargetId(targetId);
            auditLog.setIp(ip);
            auditLog.setCreatedAt(clock.instant());

            if (details != null && !details.isEmpty()) {
                Map<String, Object> sanitized = new HashMap<>();
                for (Map.Entry<String, Object> entry : details.entrySet()) {
                    String lowerKey = entry.getKey().toLowerCase();
                    if (!SENSITIVE_KEYS.contains(lowerKey)) {
                        sanitized.put(entry.getKey(), entry.getValue());
                    }
                }
                auditLog.setDetails(objectMapper.writeValueAsString(sanitized));
            }

            auditLogRepository.save(auditLog);
        } catch (Exception e) {
            log.error("Failed to write audit log entry for action {}: {}", action, e.getMessage(), e);
        }
    }
}
