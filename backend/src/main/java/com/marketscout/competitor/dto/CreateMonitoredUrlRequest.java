package com.marketscout.competitor.dto;

public record CreateMonitoredUrlRequest(
        String url,
        String scanFrequency
) {}
