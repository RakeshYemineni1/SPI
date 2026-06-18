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
    
    public void sendOtpEmail(UserModel user, String otpCode) throws Exception {
        try {
            EmailSenderProvider emailSender = session.getProvider(EmailSenderProvider.class);
            Map<String, String> smtpConfig = realm.getSmtpConfig();
            
            String subject = "Your Atomity Authentication Code";
            String textBody = buildPlainTextEmail(otpCode);
            String htmlBody = buildHtmlEmail(otpCode);
            
            emailSender.send(smtpConfig, user, subject, textBody, htmlBody);
        } catch (Exception e) {
            throw new RuntimeException("Failed to send OTP email to " + user.getEmail(), e);
        }
    }
    
    private String buildPlainTextEmail(String otpCode) {
        return String.format(
            "Your Atomity authentication code is: %s\n\n" +
            "This code will expire in 10 minutes.\n" +
            "If you did not request this code, please ignore this email.",
            otpCode
        );
    }
    
    private String buildHtmlEmail(String otpCode) {
        return String.format(
            "<!DOCTYPE html>\n" +
            "<html>\n" +
            "<head>\n" +
            "  <meta charset=\"UTF-8\">\n" +
            "  <style>\n" +
            "    body { font-family: Arial, sans-serif; background-color: #f5f5f5; }\n" +
            "    .container { max-width: 600px; margin: 0 auto; background-color: white; padding: 20px; }\n" +
            "    .header { border-bottom: 2px solid #007bff; padding-bottom: 10px; margin-bottom: 20px; }\n" +
            "    .otp-code { font-size: 32px; font-weight: bold; color: #007bff; letter-spacing: 5px; text-align: center; padding: 20px; background-color: #f0f0f0; margin: 20px 0; }\n" +
            "    .footer { border-top: 1px solid #ddd; padding-top: 20px; margin-top: 20px; font-size: 12px; color: #666; }\n" +
            "  </style>\n" +
            "</head>\n" +
            "<body>\n" +
            "  <div class=\"container\">\n" +
            "    <div class=\"header\"><h1>Atomity Authentication</h1></div>\n" +
            "    <p>Your authentication code is:</p>\n" +
            "    <div class=\"otp-code\">%s</div>\n" +
            "    <p>This code will expire in 10 minutes.</p>\n" +
            "    <p>If you did not request this code, please ignore this email.</p>\n" +
            "    <div class=\"footer\">This is an automated message. Please do not reply.</div>\n" +
            "  </div>\n" +
            "</body>\n" +
            "</html>",
            otpCode
        );
    }
}
