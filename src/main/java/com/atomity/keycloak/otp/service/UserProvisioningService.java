package com.atomity.keycloak.otp.service;

import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.models.UserModel;
import java.util.Optional;

public class UserProvisioningService {
    private final KeycloakSession session;
    private final RealmModel realm;
    
    public UserProvisioningService(KeycloakSession session, RealmModel realm) {
        this.session = session;
        this.realm = realm;
    }
    
    public Optional<UserModel> getUserByEmail(String email) {
        var userProvider = session.users();
        var user = userProvider.getUserByEmail(realm, email);
        return Optional.ofNullable(user);
    }
    
    public UserModel provisionUserJit(String email) {
        var userProvider = session.users();
        UserModel user = userProvider.addUser(realm, email);
        user.setEmail(email);
        user.setEnabled(true);
        user.setAttribute("jit_pending", java.util.List.of("true"));
        user.setAttribute("onboardingCompleted", java.util.List.of("false"));
        return user;
    }
    
    public void completeVerification(UserModel user) {
        user.setEmailVerified(true);
        user.setEnabled(true);
        assignCustomerRole(user);
        user.removeAttribute("jit_pending");
    }
    
    public void deleteUser(UserModel user) {
        session.users().removeUser(realm, user);
    }
    
    private void assignCustomerRole(UserModel user) {
        var roleProvider = session.roles();
        var clientRole = roleProvider.getRealmRole(realm, "CUSTOMER");
        
        if (clientRole != null) {
            user.grantRole(clientRole);
        } else {
            org.jboss.logging.Logger.getLogger(UserProvisioningService.class).warn("Role 'CUSTOMER' not found in realm.");
        }
    }
}
