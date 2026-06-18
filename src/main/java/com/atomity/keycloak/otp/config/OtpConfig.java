package com.atomity.keycloak.otp.config;

public class OtpConfig {
    private final String clientId;
    private final int otpLength;
    private final long otpLifetimeMs;
    private final long resendCooldownMs;
    private final int maxFailedAttempts;
    
    public OtpConfig(
            String clientId,
            int otpLength,
            long otpLifetimeMs,
            long resendCooldownMs,
            int maxFailedAttempts
    ) {
        this.clientId = clientId;
        this.otpLength = otpLength;
        this.otpLifetimeMs = otpLifetimeMs;
        this.resendCooldownMs = resendCooldownMs;
        this.maxFailedAttempts = maxFailedAttempts;
    }
    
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
    
    public String getClientId() {
        return clientId;
    }
    
    public int getOtpLength() {
        return otpLength;
    }
    
    public long getOtpLifetimeMs() {
        return otpLifetimeMs;
    }
    
    public long getResendCooldownMs() {
        return resendCooldownMs;
    }
    
    public int getMaxFailedAttempts() {
        return maxFailedAttempts;
    }
}
