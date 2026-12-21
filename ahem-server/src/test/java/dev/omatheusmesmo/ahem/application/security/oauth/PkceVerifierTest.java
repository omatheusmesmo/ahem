package dev.omatheusmesmo.ahem.application.security.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class PkceVerifierTest {

    private static final String RFC_7636_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String RFC_7636_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    @Test
    void computesAndVerifiesRfc7636S256Vector() {
        assertEquals(RFC_7636_CHALLENGE, PkceVerifier.computeChallenge(RFC_7636_VERIFIER));
        assertTrue(PkceVerifier.verifyS256(RFC_7636_VERIFIER, RFC_7636_CHALLENGE));
        assertFalse(PkceVerifier.verifyS256(RFC_7636_VERIFIER + "x", RFC_7636_CHALLENGE));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "plain", "s256", "S512" })
    void onlyS256MethodIsAccepted(String method) {
        assertFalse(PkceVerifier.isValidMethod(method));
    }

    @Test
    void acceptsS256Method() {
        assertTrue(PkceVerifier.isValidMethod("S256"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "too-short", "bad chars 1234567890123456789012345678901234567890" })
    void rejectsInvalidVerifiers(String verifier) {
        assertFalse(PkceVerifier.verifyS256(verifier, RFC_7636_CHALLENGE));
    }
}
