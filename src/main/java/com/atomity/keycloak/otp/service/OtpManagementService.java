package com.atomity.keycloak.otp.service;

import com.atomity.keycloak.otp.config.OtpConfig;
import org.keycloak.models.KeycloakSession;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.jboss.logging.Logger;

public class OtpManagementService {
    private static final Logger LOGGER = Logger.getLogger(OtpManagementService.class);
    private static final String OTP_HASH_ATTR = "otp_hash";
    private static final String OTP_EXPIRY_ATTR = "otp_expiry";
    private static final String OTP_COOLDOWN_ATTR = "otp_cooldown";
    private static final String OTP_ATTEMPTS_ATTR = "otp_attempts";
    
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final OtpConfig config;
    
    public OtpManagementService(OtpConfig config) {
        this.config = config;
    }
    
    public String generateOtp() {
        StringBuilder otp = new StringBuilder();
        for (int i = 0; i < config.otpLength(); i++) {
            otp.append(SECURE_RANDOM.nextInt(10));
        }
        return otp.toString();
    }
    
    public void storeOtp(KeycloakSession session, String email, String otpCode) {
        long now = System.currentTimeMillis();
        long expiryTime = now + config.otpLifetimeMs();
        long cooldownTime = now + config.resendCooldownMs();
        
        String otpHash = hashOtp(otpCode);
        
        Map<String, String> data = new HashMap<>();
        data.put(OTP_HASH_ATTR, otpHash);
        data.put(OTP_EXPIRY_ATTR, String.valueOf(expiryTime));
        data.put(OTP_COOLDOWN_ATTR, String.valueOf(cooldownTime));
        data.put(OTP_ATTEMPTS_ATTR, "0");
        
        int ttlSeconds = (int) (config.otpLifetimeMs() / 1000) + 60; // Add 60s buffer
        clearOtp(session, email);
        session.singleUseObjects().put("otp:" + email, ttlSeconds, data);
    }
    
    public boolean canRequestOtp(KeycloakSession session, String email) {
        Map<String, String> data = session.singleUseObjects().get("otp:" + email);
        if (data == null || !data.containsKey(OTP_COOLDOWN_ATTR)) {
            return true;
        }
        
        try {
            long cooldownTime = Long.parseLong(data.get(OTP_COOLDOWN_ATTR));
            return System.currentTimeMillis() >= cooldownTime;
        } catch (NumberFormatException e) {
            return true;
        }
    }
    
    public long getRemainingCooldownMs(KeycloakSession session, String email) {
        Map<String, String> data = session.singleUseObjects().get("otp:" + email);
        if (data == null || !data.containsKey(OTP_COOLDOWN_ATTR)) {
            return 0L;
        }
        
        try {
            long cooldownTime = Long.parseLong(data.get(OTP_COOLDOWN_ATTR));
            long remaining = cooldownTime - System.currentTimeMillis();
            return Math.max(0L, remaining);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
    
    public boolean verifyOtp(KeycloakSession session, String email, String providedCode) {
        Map<String, String> data = session.singleUseObjects().get("otp:" + email);
        if (data == null) {
            LOGGER.warn("Verify OTP failed: No data found in singleUseObjects for email " + email);
            return false;
        }
        if (!data.containsKey(OTP_EXPIRY_ATTR) || !data.containsKey(OTP_HASH_ATTR)) {
            LOGGER.warn("Verify OTP failed: Missing attributes in singleUseObjects for email " + email);
            return false;
        }
        
        try {
            long expiryTime = Long.parseLong(data.get(OTP_EXPIRY_ATTR));
            if (System.currentTimeMillis() >= expiryTime) {
                clearOtp(session, email);
                return false;
            }
        } catch (NumberFormatException e) {
            clearOtp(session, email);
            return false;
        }
        
        String storedHash = data.get(OTP_HASH_ATTR);
        String providedHash = hashOtp(providedCode);
        
        LOGGER.infof("[DEBUG-OTP] Email: '%s', Provided Code: '%s', Stored Hash: '%s', Provided Hash: '%s'", email, providedCode, storedHash, providedHash);

        boolean isValid = constantTimeEquals(storedHash, providedHash);
        
        if (!isValid) {
            LOGGER.warn("Verify OTP failed: Hash mismatch for email " + email);
            int attempts = getFailedAttempts(data);
            if (attempts + 1 >= config.maxFailedAttempts()) {
                clearOtp(session, email);
            } else {
                Map<String, String> mutableData = new HashMap<>(data);
                mutableData.put(OTP_ATTEMPTS_ATTR, String.valueOf(attempts + 1));
                int ttlSeconds = (int) (config.otpLifetimeMs() / 1000) + 60;
                clearOtp(session, email);
                session.singleUseObjects().put("otp:" + email, ttlSeconds, mutableData);
            }
        }
        
        return isValid;
    }
    
    public void clearOtp(KeycloakSession session, String email) {
        session.singleUseObjects().remove("otp:" + email);
    }
    
    private int getFailedAttempts(Map<String, String> data) {
        if (data == null || !data.containsKey(OTP_ATTEMPTS_ATTR)) {
            return 0;
        }
        
        try {
            return Integer.parseInt(data.get(OTP_ATTEMPTS_ATTR));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
    
    private String hashOtp(String otp) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(otp.getBytes());
            return Base64.getEncoder().encodeToString(hashBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
    
    private boolean constantTimeEquals(String a, String b) {
        byte[] aBytes = a.getBytes();
        byte[] bBytes = b.getBytes();
        return MessageDigest.isEqual(aBytes, bBytes);
    }
}
