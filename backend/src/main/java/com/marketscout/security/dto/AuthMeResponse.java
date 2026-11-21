package com.marketscout.security.dto;

import java.util.UUID;

public record AuthMeResponse(UUID id, String email, String fullName, String role, UUID workspaceId, boolean isDemo) {}
