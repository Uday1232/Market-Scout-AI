package com.marketscout.tenancy.dto;

import java.time.Instant;
import java.util.UUID;

public record MemberResponse(UUID id, String email, String fullName, String role, Instant createdAt) {}
