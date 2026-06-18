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

@Path("")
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
        this.session = session;
        this.realm = realm;
        this.otpService = new OtpManagementService(config);
        this.userService = new UserProvisioningService(session, realm);
        this.emailService = new EmailDispatchService(session, realm);
        this.tokenService = new TokenMintingService(session, realm, config);
    }
    
    @POST
    @Path("/send")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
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
    @Path("/verify")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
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
            LOGGER.error("Verify OTP failed", e);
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