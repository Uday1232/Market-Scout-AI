package com.marketscout.competitor.dto;

public record UpdateMonitoredUrlRequest(
        String scanFrequency,
        Boolean isActive
) {}
