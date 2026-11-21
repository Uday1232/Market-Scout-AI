package com.marketscout.alert.dto;

public record UpdateAlertChannelRequest(
        String label,
        String webhookUrl,
        String minSeverity,
        Boolean enabled
) {}
