package com.marketscout.alert.dto;

public record CreateAlertChannelRequest(
        String type,
        String label,
        String webhookUrl,
        String minSeverity
) {}
