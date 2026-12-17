package dev.omatheusmesmo.ahem.application.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;

import org.junit.jupiter.api.Test;

class PkceTest {

    @Test
    void codeChallengeMatchesRfc7636S256Vector() {
        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Pkce.codeChallenge(verifier));
    }

    @Test
    void generatesUrlSafeRandomStatesAndVerifiers() {
        SecureRandom random = new SecureRandom();
        String firstState = Pkce.generateState(random);
        String secondState = Pkce.generateState(random);
        String verifier = Pkce.generateVerifier(random);

        assertNotEquals(firstState, secondState);
        assertEquals(43, firstState.length());
        assertEquals(43, verifier.length());
        assertTrue(verifier.matches("[A-Za-z0-9_-]+"));
    }

    @Test
    void rejectsBlankVerifier() {
        assertThrows(IllegalArgumentException.class, () -> Pkce.codeChallenge("   "));
    }
}
