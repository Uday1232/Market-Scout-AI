package com.marketscout.security.dto;

public record ChangePasswordRequest(String currentPassword, String newPassword) {}
