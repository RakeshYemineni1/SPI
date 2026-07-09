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
import jakarta.enterprise.inject.Vetoed;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import java.util.Optional;

@Vetoed
public class AtomityOtpResource {
    
    private static final Logger LOGGER = Logger.getLogger(AtomityOtpResource.class);
    
    private final KeycloakSession session;
    private final RealmModel realm;
    private final OtpManagementService otpService;
    private final UserProvisioningService userService;
    private final EmailDispatchService emailService;
    private final TokenMintingService tokenService;
    
    public AtomityOtpResource(KeycloakSession session, RealmModel realm, OtpConfig config) {
        this(session, realm, config,
             new OtpManagementService(config),
             new UserProvisioningService(session, realm),
             new EmailDispatchService(session, realm),
             new TokenMintingService(session, realm, config));
    }

    AtomityOtpResource(KeycloakSession session, RealmModel realm, OtpConfig config,
                       OtpManagementService otpService, UserProvisioningService userService,
                       EmailDispatchService emailService, TokenMintingService tokenService) {
        this.session = session;
        this.realm = realm;
        this.otpService = otpService;
        this.userService = userService;
        this.emailService = emailService;
        this.tokenService = tokenService;
    }
    
    @POST
    @Path("send")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response sendOtp(SendOtpRequest request) {
        try {
            String email = request.email().toLowerCase().trim();
            
            if (!otpService.canRequestOtp(session, email)) {
                long remainingMs = otpService.getRemainingCooldownMs(session, email);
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
            LOGGER.infof("[DEBUG-SEND] Email: %s, Generated OTP: %s", email, otpCode);
            otpService.storeOtp(session, email, otpCode);
            
            try {
                emailService.sendOtpEmail(email, otpCode);
            } catch (Exception e) {
                LOGGER.error("Email dispatch failed", e);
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
            LOGGER.error("Send OTP failed", e);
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
    
    @POST
    @Path("verify")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response verifyOtp(VerifyOtpRequest request) {
        try {
            String email = request.email().toLowerCase().trim();
            String code = request.code();
            
            if (!otpService.verifyOtp(session, email, code)) {
                return Response
                    .status(401)
                    .entity(new VerifyOtpResponse(
                        "INVALID_OTP",
                        "Invalid or expired OTP code",
                        null,
                        null,
                        null,
                        null
                    ))
                    .build();
            }
            
            otpService.clearOtp(session, email);
            
            // OTP is valid! Now we either fetch the existing user or provision a new one JIT.
            Optional<UserModel> userOpt = userService.getUserByEmail(email);
            UserModel user;
            if (userOpt.isEmpty()) {
                user = userService.provisionUserJit(email);
            } else {
                user = userOpt.get();
            }
            
            userService.completeVerification(user);
            
            TokenMintingService.TokenPair tokenPair = tokenService.mintTokens(user);
            
            return Response
                .ok()
                .entity(new VerifyOtpResponse(
                    "SUCCESS",
                    "Authentication successful",
                    tokenPair.accessToken(),
                    tokenPair.refreshToken(),
                    tokenPair.expiresIn(),
                    "Bearer"
                ))
                .build();
        } catch (Exception e) {
            LOGGER.error("Verify OTP failed", e);
            if (session.getTransactionManager() != null) {
                session.getTransactionManager().setRollbackOnly();
            }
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