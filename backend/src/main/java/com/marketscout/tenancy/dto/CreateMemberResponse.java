package com.marketscout.tenancy.dto;

import java.util.UUID;

public record CreateMemberResponse(UUID id, String email, String fullName, String role, String oneTimePassword) {}
