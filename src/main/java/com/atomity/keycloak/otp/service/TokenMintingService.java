package com.atomity.keycloak.otp.service;

import com.atomity.keycloak.otp.config.OtpConfig;
import org.keycloak.events.EventBuilder;
import org.keycloak.models.AuthenticatedClientSessionModel;
import org.keycloak.models.ClientModel;
import org.keycloak.models.ClientSessionContext;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserSessionModel;
import org.keycloak.protocol.oidc.OIDCLoginProtocol;
import org.keycloak.protocol.oidc.TokenManager;
import org.keycloak.representations.AccessTokenResponse;
import org.keycloak.services.util.DefaultClientSessionContext;

public class TokenMintingService {
    private final KeycloakSession session;
    private final RealmModel realm;
    private final OtpConfig config;
    
    public record TokenPair(String accessToken, String refreshToken, long expiresIn) {}
    
    public TokenMintingService(KeycloakSession session, RealmModel realm, OtpConfig config) {
        this.session = session;
        this.realm = realm;
        this.config = config;
    }
    
    public TokenPair mintTokens(UserModel user) {
        try {
            ClientModel client = getOrCreateClient();
            session.getContext().setClient(client);
            UserSessionModel userSession = session.sessions().createUserSession(
                realm,
                user,
                user.getUsername(),
                session.getContext().getConnection().getRemoteAddr(),
                OIDCLoginProtocol.LOGIN_PROTOCOL,
                false,
                null,
                null
            );
            AuthenticatedClientSessionModel clientSession = session.sessions().createClientSession(realm, client, userSession);
            ClientSessionContext clientSessionCtx = DefaultClientSessionContext.fromClientSessionScopeParameter(clientSession, session);
            TokenManager tokenManager = new TokenManager();
            EventBuilder eventBuilder = new EventBuilder(realm, session);
            org.keycloak.representations.AccessToken accessToken = tokenManager.createClientAccessToken(session, realm, client, user, userSession, clientSessionCtx);
            String issuer = org.keycloak.services.Urls.realmIssuer(session.getContext().getUri().getBaseUri(), realm.getName());
            accessToken.issuer(issuer);
            
            AccessTokenResponse tokenResponse = tokenManager
                .responseBuilder(realm, client, eventBuilder, session, userSession, clientSessionCtx)
                .accessToken(accessToken)
                .generateAccessTokenHash()
                .generateRefreshToken()
                .generateIDToken(false)
                .build();
            return new TokenPair(tokenResponse.getToken(), tokenResponse.getRefreshToken(), tokenResponse.getExpiresIn());
        } catch (Exception e) {
            throw new RuntimeException("Failed to mint tokens for user " + user.getUsername(), e);
        }
    }
    
    private ClientModel getOrCreateClient() {
        ClientModel client = realm.getClientByClientId(config.clientId());
        if (client != null) {
            return client;
        }
        throw new RuntimeException("Client " + config.clientId() + " not found in realm");
    }
}
