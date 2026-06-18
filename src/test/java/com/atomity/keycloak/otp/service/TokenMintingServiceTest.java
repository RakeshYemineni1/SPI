package com.atomity.keycloak.otp.service;

import com.atomity.keycloak.otp.config.OtpConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.models.ClientModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class TokenMintingServiceTest {

    @Mock
    private KeycloakSession session;

    @Mock
    private RealmModel realm;

    @Mock
    private UserModel user;

    @Mock
    private ClientModel client;

    @Test
    public void testMintTokens_VerifiesClientLookup() {
        OtpConfig config = new OtpConfig("atomity-customer-api", 6, 600_000L, 30_000L, 3);
        TokenMintingService service = new TokenMintingService(session, realm, config);

        when(realm.getClientByClientId("atomity-customer-api")).thenReturn(client);

        try {
            service.mintTokens(user);
        } catch (Exception ignored) {
        }

        verify(realm).getClientByClientId("atomity-customer-api");
    }

    @Test
    public void testMintTokens_ThrowsExceptionWhenClientNotFound() {
        OtpConfig config = new OtpConfig("atomity-customer-api", 6, 600_000L, 30_000L, 3);
        TokenMintingService service = new TokenMintingService(session, realm, config);

        when(realm.getClientByClientId(anyString())).thenReturn(null);

        assertThrows(RuntimeException.class, () -> service.mintTokens(user));
    }

    @Test
    public void testMintTokens_UsesCorrectClientIdFromConfig() {
        OtpConfig config = new OtpConfig("custom-client-id", 6, 600_000L, 30_000L, 3);
        TokenMintingService service = new TokenMintingService(session, realm, config);

        when(realm.getClientByClientId("custom-client-id")).thenReturn(client);

        try {
            service.mintTokens(user);
        } catch (Exception ignored) {
        }

        verify(realm).getClientByClientId("custom-client-id");
    }
}

