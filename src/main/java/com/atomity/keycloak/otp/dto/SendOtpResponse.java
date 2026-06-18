package com.atomity.keycloak.otp.dto;

public record SendOtpResponse(
    String status,
    String message,
    Long retryAfterSeconds
) {}
