package dev.omatheusmesmo.ahem.application.security.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.Role;

class OAuthTokenSecretAndRoleTest {

    @Test
    void generatesWellFormedDistinctTokensAndHashesWithSha256() {
        SecureRandom random = new SecureRandom();
        String access = OAuthTokenSecret.generateAccessToken(random);
        String refresh = OAuthTokenSecret.generateRefreshToken(random);
        String code = OAuthTokenSecret.generateCode(random);
        String clientId = OAuthTokenSecret.generateClientId(random);

        assertTrue(OAuthTokenSecret.isAccessTokenFormat(access));
        assertTrue(OAuthTokenSecret.isRefreshTokenFormat(refresh));
        assertTrue(OAuthTokenSecret.isCodeFormat(code));
        assertTrue(clientId.startsWith(OAuthTokenSecret.CLIENT_ID_MARKER));
        assertFalse(OAuthTokenSecret.isAccessTokenFormat(refresh));
        assertNotEquals(access, OAuthTokenSecret.generateAccessToken(random));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                OAuthTokenSecret.hash("abc"));
    }

    @Test
    void defaultsToLeastPrivilegedRequestedRoleAndNeverAllowsAdmin() {
        assertEquals(Role.READER, OAuthScopeRole.defaultRequestedRole(null));
        assertEquals(Role.READER, OAuthScopeRole.defaultRequestedRole(""));
        assertEquals(Role.READER, OAuthScopeRole.defaultRequestedRole("approver reader editor"));
        assertEquals(Role.EDITOR, OAuthScopeRole.defaultRequestedRole("approver editor"));
        assertEquals(Role.EDITOR, OAuthScopeRole.defaultRequestedRole("ahem:approver"));
        assertEquals(Role.EDITOR, OAuthScopeRole.defaultRequestedRole("approver"));
        assertEquals(Role.READER, OAuthScopeRole.defaultRequestedRole("admin"));
        assertEquals(Optional.empty(), OAuthScopeRole.parseChosenRole("admin"));
        assertEquals(Optional.of(Role.EDITOR), OAuthScopeRole.parseChosenRole("editor"));
    }
}
