package com.marketscout.demo;

import java.util.UUID;

public record DemoScenarioResponse(
        UUID jobId,
        String step,
        String status,
        String message
) {}
