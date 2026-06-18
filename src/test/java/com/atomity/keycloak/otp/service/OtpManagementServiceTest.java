package com.atomity.keycloak.otp.service;

import com.atomity.keycloak.otp.config.OtpConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.models.UserModel;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OtpManagementServiceTest {
    
    @Mock
    private UserModel userModel;
    
    private OtpConfig otpConfig;
    private OtpManagementService otpManagementService;
    private Map<String, List<String>> userAttributes;
    
    @BeforeEach
    void setUp() {
        otpConfig = new OtpConfig("atomity-otp-service", 6, 600_000L, 30_000L, 3);
        otpManagementService = new OtpManagementService(otpConfig);
        userAttributes = new HashMap<>();
        
        when(userModel.getAttributes()).thenReturn(userAttributes);
        doAnswer(invocation -> {
            String name = invocation.getArgument(0);
            java.util.List<String> values = invocation.getArgument(1);
            userAttributes.put(name, values);
            return null;
        }).when(userModel).setAttribute(anyString(), anyList());
        doAnswer(invocation -> {
            String name = invocation.getArgument(0);
            userAttributes.remove(name);
            return null;
        }).when(userModel).removeAttribute(anyString());
    }
    
    @Test
    void testGenerateOtp_ValidFormat() {
        String otp = otpManagementService.generateOtp();
        
        assertNotNull(otp);
        assertEquals(6, otp.length());
        assertTrue(otp.matches("\\d{6}"));
    }
    
    @Test
    void testStoreOtp_SetHashExpiryAndCooldown() {
        String otpCode = "123456";
        long beforeStoreTime = System.currentTimeMillis();
        
        otpManagementService.storeOtp(userModel, otpCode);
        
        long afterStoreTime = System.currentTimeMillis();
        
        verify(userModel, times(4)).setAttribute(anyString(), anyList());
        
        assertTrue(userAttributes.containsKey("otp_hash"));
        assertTrue(userAttributes.containsKey("otp_expiry"));
        assertTrue(userAttributes.containsKey("otp_cooldown"));
        assertTrue(userAttributes.containsKey("otp_attempts"));
        
        List<String> expiryAttr = userAttributes.get("otp_expiry");
        assertNotNull(expiryAttr);
        assertFalse(expiryAttr.isEmpty());
        
        long expiryTime = Long.parseLong(expiryAttr.get(0));
        assertTrue(expiryTime >= beforeStoreTime + 600_000L);
        assertTrue(expiryTime <= afterStoreTime + 600_000L);
        
        List<String> attemptsAttr = userAttributes.get("otp_attempts");
        assertEquals("0", attemptsAttr.get(0));
    }
    
    @Test
    void testVerifyOtp_SuccessfulMatch() {
        String otpCode = "654321";
        setupValidOtp(otpCode);
        
        boolean result = otpManagementService.verifyOtp(userModel, otpCode);
        
        assertTrue(result);
    }
    
    @Test
    void testVerifyOtp_FailureInvalidCode() {
        String storedOtpCode = "654321";
        String providedOtpCode = "123456";
        setupValidOtp(storedOtpCode);
        
        boolean result = otpManagementService.verifyOtp(userModel, providedOtpCode);
        
        assertFalse(result);
        
        List<String> attemptsAttr = userAttributes.get("otp_attempts");
        assertEquals("1", attemptsAttr.get(0));
    }
    
    @Test
    void testVerifyOtp_BruteForceLockoutAt3Attempts() {
        String storedOtpCode = "654321";
        setupValidOtp(storedOtpCode);
        
        otpManagementService.verifyOtp(userModel, "111111");
        otpManagementService.verifyOtp(userModel, "222222");
        boolean thirdAttempt = otpManagementService.verifyOtp(userModel, "333333");
        
        assertFalse(thirdAttempt);
        
        assertTrue(userAttributes.isEmpty());
    }
    
    @Test
    void testIsOtpValid_WithinExpiryWindow() {
        long now = System.currentTimeMillis();
        long expiryTime = now + 300_000;
        
        userAttributes.put("otp_expiry", List.of(String.valueOf(expiryTime)));
        
        boolean result = otpManagementService.isOtpValid(userModel);
        
        assertTrue(result);
    }
    
    @Test
    void testIsOtpValid_AfterExpiry() {
        long now = System.currentTimeMillis();
        long expiryTime = now - 1000;
        
        userAttributes.put("otp_expiry", List.of(String.valueOf(expiryTime)));
        
        boolean result = otpManagementService.isOtpValid(userModel);
        
        assertFalse(result);
    }
    
    @Test
    void testCanRequestOtp_WithinCooldown() {
        long now = System.currentTimeMillis();
        long cooldownTime = now + 20_000;
        
        userAttributes.put("otp_cooldown", List.of(String.valueOf(cooldownTime)));
        
        boolean result = otpManagementService.canRequestOtp(userModel);
        
        assertFalse(result);
    }
    
    @Test
    void testCanRequestOtp_AfterCooldown() {
        long now = System.currentTimeMillis();
        long cooldownTime = now - 1000;
        
        userAttributes.put("otp_cooldown", List.of(String.valueOf(cooldownTime)));
        
        boolean result = otpManagementService.canRequestOtp(userModel);
        
        assertTrue(result);
    }
    
    @Test
    void testCanRequestOtp_NoCooldownSet() {
        boolean result = otpManagementService.canRequestOtp(userModel);
        
        assertTrue(result);
    }
    
    @Test
    void testGetRemainingCooldownMs_ReturnsCorrectValue() {
        long now = System.currentTimeMillis();
        long remainingMs = 15_000;
        long cooldownTime = now + remainingMs;
        
        userAttributes.put("otp_cooldown", List.of(String.valueOf(cooldownTime)));
        
        long result = otpManagementService.getRemainingCooldownMs(userModel);
        
        assertTrue(result > 0);
        assertTrue(result <= remainingMs);
    }
    
    @Test
    void testGetRemainingCooldownMs_ReturnsZeroAfterExpiry() {
        long now = System.currentTimeMillis();
        long cooldownTime = now - 5_000;
        
        userAttributes.put("otp_cooldown", List.of(String.valueOf(cooldownTime)));
        
        long result = otpManagementService.getRemainingCooldownMs(userModel);
        
        assertEquals(0L, result);
    }
    
    @Test
    void testClearOtp_RemovesAllAttributes() {
        userAttributes.put("otp_hash", List.of("hash_value"));
        userAttributes.put("otp_expiry", List.of("expiry_value"));
        userAttributes.put("otp_cooldown", List.of("cooldown_value"));
        userAttributes.put("otp_attempts", List.of("attempts_value"));
        
        otpManagementService.clearOtp(userModel);
        
        verify(userModel, times(4)).removeAttribute(anyString());
    }
    
    @Test
    void testIsPendingWithExpiredOtp_PendingAndExpired() {
        long now = System.currentTimeMillis();
        userAttributes.put("jit_pending", List.of("true"));
        userAttributes.put("otp_expiry", List.of(String.valueOf(now - 1000)));
        
        boolean result = otpManagementService.isPendingWithExpiredOtp(userModel);
        
        assertTrue(result);
    }
    
    @Test
    void testIsPendingWithExpiredOtp_PendingButNotExpired() {
        long now = System.currentTimeMillis();
        userAttributes.put("jit_pending", List.of("true"));
        userAttributes.put("otp_expiry", List.of(String.valueOf(now + 300_000)));
        
        boolean result = otpManagementService.isPendingWithExpiredOtp(userModel);
        
        assertFalse(result);
    }
    
    @Test
    void testIsPendingWithExpiredOtp_NotPending() {
        boolean result = otpManagementService.isPendingWithExpiredOtp(userModel);
        
        assertFalse(result);
    }
    
    private void setupValidOtp(String otpCode) {
        long now = System.currentTimeMillis();
        String otpHash = hashOtp(otpCode);
        
        userAttributes.put("otp_hash", List.of(otpHash));
        userAttributes.put("otp_expiry", List.of(String.valueOf(now + 600_000)));
        userAttributes.put("otp_attempts", List.of("0"));
    }
    
    private String hashOtp(String otp) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(otp.getBytes());
            return java.util.Base64.getEncoder().encodeToString(hashBytes);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
