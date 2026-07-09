package com.atomity.keycloak.otp.config;

public record OtpConfig(
    String clientId,
    int otpLength,
    long otpLifetimeMs,
    long resendCooldownMs,
    int maxFailedAttempts
) {
    public static OtpConfig createDefault() {
        return new OtpConfig(
                System.getenv("ATOMITY_OTP_CLIENT_ID") != null
                        ? System.getenv("ATOMITY_OTP_CLIENT_ID")
                        : "atomity-otp-service",
                6,
                600_000L,
                30_000L,
                3
        );
    }
}

