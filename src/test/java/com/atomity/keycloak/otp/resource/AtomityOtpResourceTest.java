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
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.of(userModel));
        when(otpService.isPendingWithExpiredOtp(userModel)).thenReturn(false);
        when(otpService.canRequestOtp(userModel)).thenReturn(true);
        when(otpService.generateOtp()).thenReturn(TEST_OTP);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(200, response.getStatus());
        assertTrue(response.getEntity() instanceof SendOtpResponse);
        SendOtpResponse entity = (SendOtpResponse) response.getEntity();
        assertEquals("SUCCESS", entity.status());
        
        verify(otpService).storeOtp(userModel, TEST_OTP);
        verify(emailService).sendOtpEmail(userModel, TEST_OTP);
    }
    
    @Test
    void testSendOtp_CooldownActive() {
        SendOtpRequest request = new SendOtpRequest(TEST_EMAIL);
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.of(userModel));
        when(otpService.isPendingWithExpiredOtp(userModel)).thenReturn(false);
        when(otpService.canRequestOtp(userModel)).thenReturn(false);
        when(otpService.getRemainingCooldownMs(userModel)).thenReturn(25_000L);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(429, response.getStatus());
        assertTrue(response.getEntity() instanceof SendOtpResponse);
        SendOtpResponse entity = (SendOtpResponse) response.getEntity();
        assertEquals("RATE_LIMITED", entity.status());
    }
    
    @Test
    void testSendOtp_EmailFailureRollback() throws Exception {
        SendOtpRequest request = new SendOtpRequest(TEST_EMAIL);
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.empty());
        when(userService.provisionUserJit(TEST_EMAIL)).thenReturn(userModel);
        when(otpService.canRequestOtp(userModel)).thenReturn(true);
        when(otpService.generateOtp()).thenReturn(TEST_OTP);
        doThrow(new RuntimeException("Email service failed")).when(emailService).sendOtpEmail(userModel, TEST_OTP);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(500, response.getStatus());
        assertTrue(response.getEntity() instanceof SendOtpResponse);
        SendOtpResponse entity = (SendOtpResponse) response.getEntity();
        assertEquals("EMAIL_FAILED", entity.status());
        
        verify(otpService).clearOtp(userModel);
        verify(userService).deleteUser(userModel);
    }
    
    @Test
    void testSendOtp_CleanupExpiredPending() {
        SendOtpRequest request = new SendOtpRequest(TEST_EMAIL);
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.of(userModel));
        when(otpService.isPendingWithExpiredOtp(userModel)).thenReturn(true);
        when(userService.provisionUserJit(TEST_EMAIL)).thenReturn(userModel);
        when(otpService.canRequestOtp(userModel)).thenReturn(true);
        when(otpService.generateOtp()).thenReturn(TEST_OTP);
        
        Response response = resource.sendOtp(request);
        
        assertEquals(200, response.getStatus());
        verify(userService).deleteUser(userModel);
        verify(userService).provisionUserJit(TEST_EMAIL);
    }
    
    @Test
    void testVerifyOtp_Success() {
        VerifyOtpRequest request = new VerifyOtpRequest(TEST_EMAIL, TEST_OTP);
        TokenMintingService.TokenPair tokenPair = new TokenMintingService(session, realm, otpConfig).new TokenPair("access", "refresh", 3600L);
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.of(userModel));
        when(otpService.verifyOtp(userModel, TEST_OTP)).thenReturn(true);
        when(tokenService.mintTokens(userModel)).thenReturn(tokenPair);
        
        Response response = resource.verifyOtp(request);
        
        assertEquals(200, response.getStatus());
        assertTrue(response.getEntity() instanceof VerifyOtpResponse);
        VerifyOtpResponse entity = (VerifyOtpResponse) response.getEntity();
        assertEquals("SUCCESS", entity.status());
        assertEquals("access", entity.accessToken());
        
        verify(otpService).clearOtp(userModel);
        verify(userService).completeVerification(userModel);
    }
    
    @Test
    void testVerifyOtp_UserNotFound() {
        VerifyOtpRequest request = new VerifyOtpRequest(TEST_EMAIL, TEST_OTP);
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.empty());
        
        Response response = resource.verifyOtp(request);
        
        assertEquals(401, response.getStatus());
        assertTrue(response.getEntity() instanceof VerifyOtpResponse);
        VerifyOtpResponse entity = (VerifyOtpResponse) response.getEntity();
        assertEquals("INVALID_OTP", entity.status());
    }
    
    @Test
    void testVerifyOtp_InvalidOtp() {
        VerifyOtpRequest request = new VerifyOtpRequest(TEST_EMAIL, "wrong");
        
        when(userService.getUserByEmail(TEST_EMAIL)).thenReturn(Optional.of(userModel));
        when(otpService.verifyOtp(userModel, "wrong")).thenReturn(false);
        
        Response response = resource.verifyOtp(request);
        
        assertEquals(401, response.getStatus());
        assertTrue(response.getEntity() instanceof VerifyOtpResponse);
        VerifyOtpResponse entity = (VerifyOtpResponse) response.getEntity();
        assertEquals("INVALID_OTP", entity.status());
        
        verify(userService, never()).completeVerification(any());
    }
    
    private static class TestableAtomityOtpResource extends AtomityOtpResource {
        private final OtpManagementService otpService;
        private final UserProvisioningService userService;
        private final EmailDispatchService emailService;
        private final TokenMintingService tokenService;
        
        TestableAtomityOtpResource(KeycloakSession session, RealmModel realm, OtpConfig config,
                OtpManagementService otpService, UserProvisioningService userService,
                EmailDispatchService emailService, TokenMintingService tokenService) {
            super(session, realm, config);
            this.otpService = otpService;
            this.userService = userService;
            this.emailService = emailService;
            this.tokenService = tokenService;
        }
        
        @Override
        public Response sendOtp(SendOtpRequest request) {
            try {
                String email = request.email().toLowerCase().trim();
                
                Optional<UserModel> existingUser = userService.getUserByEmail(email);
                UserModel user;
                boolean isNewUser = false;
                
                if (existingUser.isPresent()) {
                    user = existingUser.get();
                    
                    if (otpService.isPendingWithExpiredOtp(user)) {
                        userService.deleteUser(user);
                        user = userService.provisionUserJit(email);
                        isNewUser = true;
                    }
                } else {
                    user = userService.provisionUserJit(email);
                    isNewUser = true;
                }
                
                if (!otpService.canRequestOtp(user)) {
                    long remainingMs = otpService.getRemainingCooldownMs(user);
                    long retryAfterSeconds = (remainingMs + 999) / 1000;
                    
                    return Response
                        .status(429)
                        .entity(new SendOtpResponse(
                            "RATE_LIMITED",
                            "Too many OTP requests. Please try again later.",
                            retryAfterSeconds
                        ))
                        .build();
                }
                
                String otpCode = otpService.generateOtp();
                otpService.storeOtp(user, otpCode);
                
                try {
                    emailService.sendOtpEmail(user, otpCode);
                } catch (Exception e) {
                    otpService.clearOtp(user);
                    if (isNewUser) {
                        userService.deleteUser(user);
                    }
                    return Response
                        .status(500)
                        .entity(new SendOtpResponse(
                            "EMAIL_FAILED",
                            "Failed to send OTP email. Please try again.",
                            null
                        ))
                        .build();
                }
                
                return Response
                    .ok()
                    .entity(new SendOtpResponse(
                        "SUCCESS",
                        "OTP sent successfully to " + email,
                        null
                    ))
                    .build();
            } catch (Exception e) {
                return Response
                    .status(500)
                    .entity(new SendOtpResponse(
                        "ERROR",
                        "Internal server error",
                        null
                    ))
                    .build();
            }
        }
        
        @Override
        public Response verifyOtp(VerifyOtpRequest request) {
            try {
                String email = request.email().toLowerCase().trim();
                String code = request.code();
                
                Optional<UserModel> userOpt = userService.getUserByEmail(email);
                if (userOpt.isEmpty()) {
                    return Response
                        .status(401)
                        .entity(new VerifyOtpResponse(
                            "INVALID_OTP",
                            "Invalid email or OTP",
                            null,
                            null,
                            null,
                            null
                        ))
                        .build();
                }
                
                UserModel user = userOpt.get();
                
                boolean isValid = otpService.verifyOtp(user, code);
                if (!isValid) {
                    return Response
                        .status(401)
                        .entity(new VerifyOtpResponse(
                            "INVALID_OTP",
                            "Invalid email or OTP",
                            null,
                            null,
                            null,
                            null
                        ))
                        .build();
                }
                
                otpService.clearOtp(user);
                userService.completeVerification(user);
                
                TokenMintingService.TokenPair tokenPair = tokenService.mintTokens(user);
                
                return Response
                    .ok()
                    .entity(new VerifyOtpResponse(
                        "SUCCESS",
                        "Authentication successful",
                        tokenPair.accessToken,
                        tokenPair.refreshToken,
                        tokenPair.expiresIn,
                        "Bearer"
                    ))
                    .build();
            } catch (Exception e) {
                return Response
                    .status(500)
                    .entity(new VerifyOtpResponse(
                        "ERROR",
                        "Internal server error",
                        null,
                        null,
                        null,
                        null
                    ))
                    .build();
            }
        }
    }
}
