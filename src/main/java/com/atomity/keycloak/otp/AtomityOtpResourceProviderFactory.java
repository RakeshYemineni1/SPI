package com.atomity.keycloak.otp;

import com.atomity.keycloak.otp.config.OtpConfig;
import com.atomity.keycloak.otp.resource.AtomityOtpResource;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;
import org.keycloak.services.resource.RealmResourceProvider;
import org.keycloak.services.resource.RealmResourceProviderFactory;

import org.keycloak.models.utils.KeycloakModelUtils;
import org.jboss.logging.Logger;

public class AtomityOtpResourceProviderFactory implements RealmResourceProviderFactory {
    
    private static final Logger LOGGER = Logger.getLogger(AtomityOtpResourceProviderFactory.class);
    public static final String PROVIDER_ID = "atomity-otp";
    
    @Override
    public RealmResourceProvider create(KeycloakSession session) {
        return new AtomityOtpResourceProvider(session);
    }
    
    @Override
    public void init(org.keycloak.Config.Scope config) {
    }
    
    @Override
    public void postInit(KeycloakSessionFactory factory) {
    }
    
    @Override
    public void close() {
    }
    
    @Override
    public String getId() {
        return PROVIDER_ID;
    }
    
    public static class AtomityOtpResourceProvider implements RealmResourceProvider {
        private final KeycloakSession session;
        private final OtpConfig config;
        
        public AtomityOtpResourceProvider(KeycloakSession session) {
            this.session = session;
            this.config = OtpConfig.createDefault();
        }
        
        @Override
        public Object getResource() {
            RealmModel realm = session.getContext().getRealm();
            return new AtomityOtpResource(session, realm, config);
        }
        
        @Override
        public void close() {
        }
    }
}
