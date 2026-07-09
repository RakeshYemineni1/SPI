package com.atomity.keycloak.otp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.email.EmailSenderProvider;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmailDispatchServiceTest {
    
    @Mock
    private KeycloakSession session;
    
    @Mock
    private RealmModel realm;
    
    @Mock
    private EmailSenderProvider emailSenderProvider;
    
    private EmailDispatchService emailDispatchService;
    private static final String TEST_EMAIL = "test@example.com";
    private static final String TEST_OTP = "123456";
    
    @BeforeEach
    void setUp() {
        when(session.getProvider(EmailSenderProvider.class)).thenReturn(emailSenderProvider);
        when(realm.getSmtpConfig()).thenReturn(new HashMap<>());
        emailDispatchService = new EmailDispatchService(session, realm);
    }
    
    @Test
    void testSendOtpEmail_Success() throws Exception {
        doNothing().when(emailSenderProvider).send(any(), any(UserModel.class), anyString(), anyString(), any());
        
        emailDispatchService.sendOtpEmail(TEST_EMAIL, TEST_OTP);
        
        verify(emailSenderProvider, times(1)).send(
                any(),
                any(UserModel.class),
                contains("Verification Code"),
                contains(TEST_OTP),
                isNull()
        );
    }
    
    @Test
    void testSendOtpEmail_ThrowsExceptionOnProviderFailure() throws Exception {
        doThrow(new RuntimeException("SMTP connection failed"))
                .when(emailSenderProvider).send(any(), any(UserModel.class), anyString(), anyString(), any());
        
        assertThrows(Exception.class, () -> emailDispatchService.sendOtpEmail(TEST_EMAIL, TEST_OTP));
        
        verify(emailSenderProvider, times(1)).send(any(), any(UserModel.class), anyString(), anyString(), any());
    }
    
    @Test
    void testSendOtpEmail_SendsCorrectEmailFormat() throws Exception {
        doNothing().when(emailSenderProvider).send(any(), any(UserModel.class), anyString(), anyString(), any());
        
        assertDoesNotThrow(() -> emailDispatchService.sendOtpEmail(TEST_EMAIL, TEST_OTP));
        
        verify(emailSenderProvider).send(
                any(),
                any(UserModel.class),
                argThat(subject -> subject != null && subject.contains("Verification")),
                argThat(text -> text != null && text.contains(TEST_OTP)),
                isNull()
        );
    }
}
