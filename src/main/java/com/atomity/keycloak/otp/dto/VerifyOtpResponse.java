package com.atomity.keycloak.otp.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record VerifyOtpResponse(
    String status,
    String message,
    String accessToken,
    String refreshToken,
    Long expiresIn,
    String tokenType
) {}
