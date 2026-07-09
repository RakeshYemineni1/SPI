package com.atomity.keycloak.otp.service;

import com.atomity.keycloak.otp.config.OtpConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.SingleUseObjectProvider;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OtpManagementServiceTest {
    
    @Mock
    private KeycloakSession session;
    
    @Mock
    private SingleUseObjectProvider singleUseObjects;
    
    private OtpConfig otpConfig;
    private OtpManagementService otpManagementService;
    private Map<String, Map<String, String>> mockCache;
    
    private static final String TEST_EMAIL = "test@example.com";
    private static final String TEST_OTP = "123456";
    
    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        otpConfig = new OtpConfig("atomity-otp-service", 6, 600_000L, 30_000L, 3);
        otpManagementService = new OtpManagementService(otpConfig);
        mockCache = new HashMap<>();
        
        when(session.singleUseObjects()).thenReturn(singleUseObjects);
        
        // Mock put(key, ttl, map) supporting both long and int variants
        doAnswer(invocation -> {
            String key = invocation.getArgument(0);
            Map<String, String> data = invocation.getArgument(2);
            mockCache.put(key, new HashMap<>(data));
            return null;
        }).when(singleUseObjects).put(any(), anyLong(), any());
        
        // Mock get(key)
        when(singleUseObjects.get(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            return mockCache.get(key);
        });
        
        // Mock remove(key)
        when(singleUseObjects.remove(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            return mockCache.remove(key);
        });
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
        long beforeStoreTime = System.currentTimeMillis();
        
        otpManagementService.storeOtp(session, TEST_EMAIL, TEST_OTP);
        
        long afterStoreTime = System.currentTimeMillis();
        
        String cacheKey = "otp:" + TEST_EMAIL;
        assertTrue(mockCache.containsKey(cacheKey));
        
        Map<String, String> data = mockCache.get(cacheKey);
        assertTrue(data.containsKey("otp_hash"));
        assertTrue(data.containsKey("otp_expiry"));
        assertTrue(data.containsKey("otp_cooldown"));
        assertTrue(data.containsKey("otp_attempts"));
        
        long expiryTime = Long.parseLong(data.get("otp_expiry"));
        assertTrue(expiryTime >= beforeStoreTime + 600_000L);
        assertTrue(expiryTime <= afterStoreTime + 600_000L);
        
        assertEquals("0", data.get("otp_attempts"));
    }
    
    @Test
    void testVerifyOtp_SuccessfulMatch() {
        otpManagementService.storeOtp(session, TEST_EMAIL, TEST_OTP);
        
        boolean result = otpManagementService.verifyOtp(session, TEST_EMAIL, TEST_OTP);
        
        assertTrue(result);
    }
    
    @Test
    void testVerifyOtp_FailureInvalidCode() {
        otpManagementService.storeOtp(session, TEST_EMAIL, TEST_OTP);
        
        boolean result = otpManagementService.verifyOtp(session, TEST_EMAIL, "wrong");
        
        assertFalse(result);
        
        Map<String, String> data = mockCache.get("otp:" + TEST_EMAIL);
        assertEquals("1", data.get("otp_attempts"));
    }
    
    @Test
    void testVerifyOtp_BruteForceLockoutAt3Attempts() {
        otpManagementService.storeOtp(session, TEST_EMAIL, TEST_OTP);
        
        assertFalse(otpManagementService.verifyOtp(session, TEST_EMAIL, "111111"));
        assertFalse(otpManagementService.verifyOtp(session, TEST_EMAIL, "222222"));
        assertFalse(otpManagementService.verifyOtp(session, TEST_EMAIL, "333333"));
        
        assertFalse(mockCache.containsKey("otp:" + TEST_EMAIL));
    }
    
    @Test
    void testIsOtpValid_WithinExpiryWindow() {
        long now = System.currentTimeMillis();
        Map<String, String> data = new HashMap<>();
        data.put("otp_expiry", String.valueOf(now + 300_000));
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        boolean result = otpManagementService.isOtpValid(session, TEST_EMAIL);
        
        assertTrue(result);
    }
    
    @Test
    void testIsOtpValid_AfterExpiry() {
        long now = System.currentTimeMillis();
        Map<String, String> data = new HashMap<>();
        data.put("otp_expiry", String.valueOf(now - 1000));
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        boolean result = otpManagementService.isOtpValid(session, TEST_EMAIL);
        
        assertFalse(result);
    }
    
    @Test
    void testCanRequestOtp_WithinCooldown() {
        long now = System.currentTimeMillis();
        Map<String, String> data = new HashMap<>();
        data.put("otp_cooldown", String.valueOf(now + 20_000));
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        boolean result = otpManagementService.canRequestOtp(session, TEST_EMAIL);
        
        assertFalse(result);
    }
    
    @Test
    void testCanRequestOtp_AfterCooldown() {
        long now = System.currentTimeMillis();
        Map<String, String> data = new HashMap<>();
        data.put("otp_cooldown", String.valueOf(now - 1000));
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        boolean result = otpManagementService.canRequestOtp(session, TEST_EMAIL);
        
        assertTrue(result);
    }
    
    @Test
    void testCanRequestOtp_NoCooldownSet() {
        boolean result = otpManagementService.canRequestOtp(session, TEST_EMAIL);
        
        assertTrue(result);
    }
    
    @Test
    void testGetRemainingCooldownMs_ReturnsCorrectValue() {
        long now = System.currentTimeMillis();
        long remainingMs = 15_000;
        Map<String, String> data = new HashMap<>();
        data.put("otp_cooldown", String.valueOf(now + remainingMs));
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        long result = otpManagementService.getRemainingCooldownMs(session, TEST_EMAIL);
        
        assertTrue(result > 0);
        assertTrue(result <= remainingMs);
    }
    
    @Test
    void testGetRemainingCooldownMs_ReturnsZeroAfterExpiry() {
        long now = System.currentTimeMillis();
        Map<String, String> data = new HashMap<>();
        data.put("otp_cooldown", String.valueOf(now - 5000));
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        long result = otpManagementService.getRemainingCooldownMs(session, TEST_EMAIL);
        
        assertEquals(0L, result);
    }
    
    @Test
    void testClearOtp_RemovesAllAttributes() {
        Map<String, String> data = new HashMap<>();
        data.put("otp_hash", "hash");
        mockCache.put("otp:" + TEST_EMAIL, data);
        
        otpManagementService.clearOtp(session, TEST_EMAIL);
        
        assertFalse(mockCache.containsKey("otp:" + TEST_EMAIL));
    }
}
