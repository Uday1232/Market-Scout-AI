package com.marketscout.security.dto;

public record RegisterRequest(String workspaceName, String email, String password, String fullName) {}
