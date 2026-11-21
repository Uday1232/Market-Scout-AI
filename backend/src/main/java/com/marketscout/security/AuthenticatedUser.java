package com.marketscout.security;

import java.io.Serializable;
import java.util.UUID;

public record AuthenticatedUser(
    UUID userId,
    UUID workspaceId,
    String role,
    boolean demoWorkspace
) implements Serializable {}
