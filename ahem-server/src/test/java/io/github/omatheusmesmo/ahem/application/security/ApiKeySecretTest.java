package io.github.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ApiKeySecretTest {

    @Test
    void generatedKeysAreWellFormedAndDiffer() {
        SecureRandom random = new SecureRandom();
        String first = ApiKeySecret.generate(random);
        String second = ApiKeySecret.generate(random);

        assertTrue(first.matches("ahm_[A-Za-z0-9_-]{43}"));
        assertTrue(ApiKeySecret.isWellFormed(first));
        assertNotEquals(first, second);
    }

    @Test
    void hashIsTheLowercaseHexSha256OfTheKey() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ApiKeySecret.hash("abc"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "ahm_short", "sk_0123456789012345678901234567890123456789",
            "ahm_0123456789 0123456789012345678901234567", "ahm_01234567890123456789012345678901234\n" })
    void weakOrForeignKeysAreNotWellFormed(String key) {
        assertFalse(ApiKeySecret.isWellFormed(key));
    }
}
