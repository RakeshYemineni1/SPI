package com.atomity.keycloak.otp.resource;

import com.atomity.keycloak.otp.config.OtpConfig;
import com.atomity.keycloak.otp.dto.SendOtpRequest;
import com.atomity.keycloak.otp.dto.SendOtpResponse;
import com.atomity.keycloak.otp.dto.VerifyOtpRequest;
import com.atomity.keycloak.otp.dto.VerifyOtpResponse;
import com.atomity.keycloak.otp.service.EmailDispatchService;
import com.atomity.keycloak.otp.service.OtpManagementService;
import com.atomity.keycloak.otp.service.TokenMintingService;
import com.atomity.keycloak.otp.service.UserProvisioningService;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.models.KeycloakSession;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AtomityOtpResourceTest {
    
    @Mock
    private OtpManagementService otpService;
    
    @Mock
    private UserProvisioningService userService;
    
    @Mock
    private EmailDispatchService emailService;
    
    @Mock
    private TokenMintingService tokenService;
    
    @Mock
    private KeycloakSession session;
    
    @Mock
    private RealmModel realm;
    
    @Mock
    private UserModel userModel;
    
    private OtpConfig otpConfig;
    private AtomityOtpResource resource;
    private static final String TEST_EMAIL = "test@example.com";
    private static final String TEST_OTP = "123456";
    
    @BeforeEach
    void setUp() {
        otpConfig = new OtpConfig("atomity-otp-service", 6, 600_000L, 30_000L, 3);
        resource = new TestableAtomityOtpResource(session, realm, otpConfig, otpService, userService, emailService, tokenService);
    }
    
    @Test
    void testSendOtp_Success() throws Exception {
        SendOtpRequest request = new SendOtpRequest(TEST_EMAIL);
        
        when(otpService.canRequestOtp(session, TEST_EMAIL)).thenReturn(true);
        when(otpService.generateOtp()).thenReturn(TEST_OTP);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(200, response.getStatus());
        assertTrue(response.getEntity() instanceof SendOtpResponse);
        SendOtpResponse entity = (SendOtpResponse) response.getEntity();
        assertEquals("SUCCESS", entity.status());
        
        verify(otpService).storeOtp(session, TEST_EMAIL, TEST_OTP);
        verify(emailService).sendOtpEmail(TEST_EMAIL, TEST_OTP);
    }
    
    @Test
    void testSendOtp_CooldownActive() {
        SendOtpRequest request = new SendOtpRequest(TEST_EMAIL);
        
        when(otpService.canRequestOtp(session, TEST_EMAIL)).thenReturn(false);
        when(otpService.getRemainingCooldownMs(session, TEST_EMAIL)).thenReturn(25_000L);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(429, response.getStatus());
        assertTrue(response.getEntity() instanceof SendOtpResponse);
        SendOtpResponse entity = (SendOtpResponse) response.getEntity();
        assertEquals("RATE_LIMITED", entity.status());
    }
    
    @Test
    void testSendOtp_EmailFailureRollback() throws Exception {
        SendOtpRequest request = new SendOtpRequest(TEST_EMAIL);
        
        when(otpService.canRequestOtp(session, TEST_EMAIL)).thenReturn(true);
        when(otpService.generateOtp()).thenReturn(TEST_OTP);
        
        doThrow(new RuntimeException("Email service failed")).when(emailService).sendOtpEmail(TEST_EMAIL, TEST_OTP);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(500, response.getStatus());
        assertTrue(response.getEntity() instanceof SendOtpResponse);
        SendOtpResponse entity = (SendOtpResponse) response.getEntity();
        assertEquals("EMAIL_FAILED", entity.status());
    }
    
    @Test
    void testVerifyOtp_Success() {
        VerifyOtpRequest request = new VerifyOtpRequest(TEST_EMAIL, TEST_OTP);
        TokenMintingService.TokenPair tokenPair = new TokenMintingService.TokenPair("access", "refresh", 3600L);
        
        when(otpService.verifyOtp(session, TEST_EMAIL, TEST_OTP)).thenReturn(true);
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.of(userModel));
        when(tokenService.mintTokens(userModel)).thenReturn(tokenPair);
        
        Response response = resource.verifyOtp(request);
        
        assertEquals(200, response.getStatus());
        assertTrue(response.getEntity() instanceof VerifyOtpResponse);
        VerifyOtpResponse entity = (VerifyOtpResponse) response.getEntity();
        assertEquals("SUCCESS", entity.status());
        assertEquals("access", entity.accessToken());
        
        verify(otpService).clearOtp(session, TEST_EMAIL);
        verify(userService).completeVerification(userModel);
    }
    
    @Test
    void testVerifyOtp_UserNotFoundButProvisioned() {
        VerifyOtpRequest request = new VerifyOtpRequest(TEST_EMAIL, TEST_OTP);
        TokenMintingService.TokenPair tokenPair = new TokenMintingService.TokenPair("access", "refresh", 3600L);
        
        when(otpService.verifyOtp(session, TEST_EMAIL, TEST_OTP)).thenReturn(true);
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.empty());
        when(userService.provisionUserJit(TEST_EMAIL)).thenReturn(userModel);
        when(tokenService.mintTokens(userModel)).thenReturn(tokenPair);
        
        Response response = resource.verifyOtp(request);
        
        assertEquals(200, response.getStatus());
        verify(userService).provisionUserJit(TEST_EMAIL);
        verify(userService).completeVerification(userModel);
    }
    
    @Test
    void testVerifyOtp_InvalidOtp() {
        VerifyOtpRequest request = new VerifyOtpRequest(TEST_EMAIL, "wrong");
        
        when(otpService.verifyOtp(session, TEST_EMAIL, "wrong")).thenReturn(false);
        
        Response response = resource.verifyOtp(request);
        
        assertEquals(401, response.getStatus());
        assertTrue(response.getEntity() instanceof VerifyOtpResponse);
        VerifyOtpResponse entity = (VerifyOtpResponse) response.getEntity();
        assertEquals("INVALID_OTP", entity.status());
        
        verify(userService, never()).completeVerification(any());
    }
    
    private static class TestableAtomityOtpResource extends AtomityOtpResource {
        TestableAtomityOtpResource(KeycloakSession session, RealmModel realm, OtpConfig config,
                OtpManagementService otpService, UserProvisioningService userService,
                EmailDispatchService emailService, TokenMintingService tokenService) {
            super(session, realm, config, otpService, userService, emailService, tokenService);
        }
    }
}
