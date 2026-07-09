package com.atomity.keycloak.otp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.models.KeycloakSession;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.keycloak.models.RealmModel;
import org.keycloak.models.RoleModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserProvider;
import org.keycloak.models.RoleProvider;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserProvisioningServiceTest {
    
    @Mock
    private KeycloakSession session;
    
    @Mock
    private RealmModel realm;
    
    @Mock
    private UserProvider userProvider;
    
    @Mock
    private RoleProvider roleProvider;
    
    @Mock
    private UserModel userModel;
    
    @Mock
    private RoleModel customerRole;
    
    private UserProvisioningService userProvisioningService;
    private static final String TEST_EMAIL = "test@example.com";
    
    @BeforeEach
    void setUp() {
        when(session.users()).thenReturn(userProvider);
        when(session.roles()).thenReturn(roleProvider);
        userProvisioningService = new UserProvisioningService(session, realm);
    }
    
    @Test
    void testGetUserByEmail_UserExists() {
        when(userProvider.getUserByEmail(realm, TEST_EMAIL)).thenReturn(userModel);
        
        Optional<UserModel> result = userProvisioningService.getUserByEmail(TEST_EMAIL);
        
        assertTrue(result.isPresent());
        assertEquals(userModel, result.get());
        verify(userProvider).getUserByEmail(realm, TEST_EMAIL);
    }
    
    @Test
    void testGetUserByEmail_UserNotExists() {
        when(userProvider.getUserByEmail(realm, TEST_EMAIL)).thenReturn(null);
        
        Optional<UserModel> result = userProvisioningService.getUserByEmail(TEST_EMAIL);
        
        assertTrue(result.isEmpty());
    }
    
    @Test
    void testProvisionUserJit_CreatesPendingUser() {
        when(userProvider.addUser(realm, TEST_EMAIL)).thenReturn(userModel);
        
        UserModel result = userProvisioningService.provisionUserJit(TEST_EMAIL);
        
        assertEquals(userModel, result);
        verify(userModel).setEmail(TEST_EMAIL);
        verify(userModel).setEnabled(true);
        verify(userModel).setAttribute("jit_pending", java.util.List.of("true"));
        verify(userModel).setAttribute("onboardingCompleted", java.util.List.of("false"));
    }
    
    @Test
    void testProvisionUserJit_DoesNotSetEmailVerified() {
        when(userProvider.addUser(realm, TEST_EMAIL)).thenReturn(userModel);
        
        userProvisioningService.provisionUserJit(TEST_EMAIL);
        
        verify(userModel, never()).setEmailVerified(true);
    }
    
    @Test
    void testProvisionUserJit_DoesNotGrantRole() {
        when(userProvider.addUser(realm, TEST_EMAIL)).thenReturn(userModel);
        when(roleProvider.getRealmRole(realm, "CUSTOMER")).thenReturn(customerRole);
        
        userProvisioningService.provisionUserJit(TEST_EMAIL);
        
        verify(userModel, never()).grantRole(any(RoleModel.class));
    }
    
    @Test
    void testCompleteVerification_SetEmailVerifiedAndGrantRole() {
        when(roleProvider.getRealmRole(realm, "CUSTOMER")).thenReturn(customerRole);
        
        userProvisioningService.completeVerification(userModel);
        
        verify(userModel).setEmailVerified(true);
        verify(userModel).grantRole(customerRole);
        verify(userModel).removeAttribute("jit_pending");
    }
    
    @Test
    void testCompleteVerification_RemovesPendingFlag() {
        when(roleProvider.getRealmRole(realm, "CUSTOMER")).thenReturn(customerRole);
        
        userProvisioningService.completeVerification(userModel);
        
        verify(userModel).removeAttribute("jit_pending");
    }
    
    @Test
    void testCompleteVerification_RoleNotFound() {
        when(roleProvider.getRealmRole(realm, "CUSTOMER")).thenReturn(null);
        
        userProvisioningService.completeVerification(userModel);
        
        verify(userModel).setEmailVerified(true);
        verify(userModel, never()).grantRole(any(RoleModel.class));
        verify(userModel).removeAttribute("jit_pending");
    }
    
    @Test
    void testDeleteUser_RemovesUserFromSession() {
        userProvisioningService.deleteUser(userModel);
        
        verify(userProvider).removeUser(realm, userModel);
    }
}
