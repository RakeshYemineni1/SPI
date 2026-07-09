package com.atomity.keycloak.otp.service;

import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.email.EmailSenderProvider;
import java.util.Map;

public class EmailDispatchService {
    private final KeycloakSession session;
    private final RealmModel realm;
    
    public EmailDispatchService(KeycloakSession session, RealmModel realm) {
        this.session = session;
        this.realm = realm;
    }
    
    public void sendOtpEmail(String email, String otpCode) throws Exception {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("User email is missing");
        }
        try {
            EmailSenderProvider emailSender = session.getProvider(EmailSenderProvider.class);
            Map<String, String> smtpConfig = realm.getSmtpConfig();
            
            String subject = "Atomity Verification Code";
            String textBody = buildPlainTextEmail(otpCode);
            // Create a lightweight in-memory dummy user just to satisfy the EmailSenderProvider interface
            UserModel dummyUser = (UserModel) java.lang.reflect.Proxy.newProxyInstance(
                UserModel.class.getClassLoader(),
                new Class[]{UserModel.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getEmail".equals(name) || "getUsername".equals(name)) return email;
                    if ("getRealm".equals(name)) return realm;
                    if ("getId".equals(name)) return "dummy-id";
                    if (method.getReturnType().equals(boolean.class)) return false;
                    if (method.getReturnType().equals(int.class)) return 0;
                    return null;
                }
            );
            
            // Pass null for the HTML body to force a pure plain-text email delivery
            emailSender.send(smtpConfig, dummyUser, subject, textBody, null);
        } catch (Exception e) {
            throw new RuntimeException("Failed to send OTP email to " + email, e);
        }
    }
    
    private String buildPlainTextEmail(String otpCode) {
        return String.format(
            "Atomity Verification\n\n" +
            "Your 6-digit authentication code is:\n\n" +
            "  %s\n\n" +
            "This code will expire in 5 minutes.\n" +
            "If you did not request this code, you can safely ignore this email.\n\n" +
            "- The Atomity Security Team",
            otpCode
        );
    }
}
