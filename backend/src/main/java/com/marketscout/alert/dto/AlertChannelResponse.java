package com.marketscout.alert.dto;

import java.time.Instant;
import java.util.UUID;

public record AlertChannelResponse(
        UUID id,
        String type,
        String label,
        String webhookHost,
        String maskedWebhookUrl,
        String minSeverity,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt
) {}
