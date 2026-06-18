package com.atomity.keycloak.otp.service;

import com.atomity.keycloak.otp.config.OtpConfig;
import org.keycloak.models.UserModel;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

public class OtpManagementService {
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
        for (int i = 0; i < config.getOtpLength(); i++) {
            otp.append(SECURE_RANDOM.nextInt(10));
        }
        return otp.toString();
    }
    
    public void storeOtp(UserModel user, String otpCode) {
        long now = System.currentTimeMillis();
        long expiryTime = now + config.getOtpLifetimeMs();
        long cooldownTime = now + config.getResendCooldownMs();
        
        String otpHash = hashOtp(otpCode);
        user.setAttribute(OTP_HASH_ATTR, java.util.List.of(otpHash));
        user.setAttribute(OTP_EXPIRY_ATTR, java.util.List.of(String.valueOf(expiryTime)));
        user.setAttribute(OTP_COOLDOWN_ATTR, java.util.List.of(String.valueOf(cooldownTime)));
        user.setAttribute(OTP_ATTEMPTS_ATTR, java.util.List.of("0"));
    }
    
    public boolean canRequestOtp(UserModel user) {
        Optional<String> cooldownAttr = getFirstAttribute(user, OTP_COOLDOWN_ATTR);
        if (cooldownAttr.isEmpty()) {
            return true;
        }
        
        try {
            long cooldownTime = Long.parseLong(cooldownAttr.get());
            return System.currentTimeMillis() >= cooldownTime;
        } catch (NumberFormatException e) {
            return true;
        }
    }
    
    public long getRemainingCooldownMs(UserModel user) {
        Optional<String> cooldownAttr = getFirstAttribute(user, OTP_COOLDOWN_ATTR);
        if (cooldownAttr.isEmpty()) {
            return 0L;
        }
        
        try {
            long cooldownTime = Long.parseLong(cooldownAttr.get());
            long remaining = cooldownTime - System.currentTimeMillis();
            return Math.max(0L, remaining);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
    
    public boolean isOtpValid(UserModel user) {
        Optional<String> expiryAttr = getFirstAttribute(user, OTP_EXPIRY_ATTR);
        if (expiryAttr.isEmpty()) {
            return false;
        }
        
        try {
            long expiryTime = Long.parseLong(expiryAttr.get());
            return System.currentTimeMillis() < expiryTime;
        } catch (NumberFormatException e) {
            return false;
        }
    }
    
    public boolean verifyOtp(UserModel user, String providedCode) {
        if (!isOtpValid(user)) {
            clearOtp(user);
            return false;
        }
        
        Optional<String> storedHashAttr = getFirstAttribute(user, OTP_HASH_ATTR);
        if (storedHashAttr.isEmpty()) {
            return false;
        }
        
        String providedHash = hashOtp(providedCode);
        boolean isValid = constantTimeEquals(storedHashAttr.get(), providedHash);
        
        if (!isValid) {
            incrementFailedAttempts(user);
            int attempts = getFailedAttempts(user);
            
            if (attempts >= config.getMaxFailedAttempts()) {
                clearOtp(user);
            }
        }
        
        return isValid;
    }
    
    public void clearOtp(UserModel user) {
        user.removeAttribute(OTP_HASH_ATTR);
        user.removeAttribute(OTP_EXPIRY_ATTR);
        user.removeAttribute(OTP_COOLDOWN_ATTR);
        user.removeAttribute(OTP_ATTEMPTS_ATTR);
    }
    
    public boolean isPendingWithExpiredOtp(UserModel user) {
        var attributes = user.getAttributes();
        if (attributes == null || !attributes.containsKey("jit_pending")) {
            return false;
        }
        
        var pendingValues = attributes.get("jit_pending");
        if (pendingValues == null || pendingValues.isEmpty()) {
            return false;
        }
        
        String isPending = pendingValues.get(0);
        if (!"true".equals(isPending)) {
            return false;
        }
        
        return !isOtpValid(user);
    }
    
    private void incrementFailedAttempts(UserModel user) {
        int currentAttempts = getFailedAttempts(user);
        user.setAttribute(OTP_ATTEMPTS_ATTR, java.util.List.of(String.valueOf(currentAttempts + 1)));
    }
    
    private int getFailedAttempts(UserModel user) {
        Optional<String> attemptsAttr = getFirstAttribute(user, OTP_ATTEMPTS_ATTR);
        if (attemptsAttr.isEmpty()) {
            return 0;
        }
        
        try {
            return Integer.parseInt(attemptsAttr.get());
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
    
    private Optional<String> getFirstAttribute(UserModel user, String attributeName) {
        var attributes = user.getAttributes();
        if (attributes == null || !attributes.containsKey(attributeName)) {
            return Optional.empty();
        }
        
        var values = attributes.get(attributeName);
        if (values == null || values.isEmpty()) {
            return Optional.empty();
        }
        
        return Optional.of(values.get(0));
    }
}
