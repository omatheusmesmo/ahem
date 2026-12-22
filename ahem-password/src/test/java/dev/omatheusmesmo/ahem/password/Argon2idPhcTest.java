package dev.omatheusmesmo.ahem.password;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class Argon2idPhcTest {

    private static final String ARGON2_CLI_VECTOR = "$argon2id$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw";
    private static final String PASSWORD = "a-long-enough-passphrase";

    private final Argon2idPhc phc = new Argon2idPhc(new SecureRandom());

    @Test
    void hashWithGivenCostRoundTripsThroughParse() {
        String encoded = phc.hash(PASSWORD.toCharArray(), 64, 1, 1);

        assertTrue(encoded.startsWith("$argon2id$v=19$m=64,t=1,p=1$"), encoded);
        assertTrue(phc.isValid(encoded));
        Argon2idPhc.Parsed parsed = phc.parse(encoded).orElseThrow();
        assertEquals(16, parsed.salt().length);
        assertEquals(32, parsed.hash().length);
        assertArrayEquals(parsed.hash(), phc.derive(PASSWORD.toCharArray(), parsed));
        parsed.clear();
    }

    @Test
    void defaultHashUsesTheServerCostAndA256BitOutput() {
        String encoded = phc.hash(PASSWORD.toCharArray());

        assertTrue(encoded.startsWith("$argon2id$v=19$m=19456,t=2,p=1$"), encoded);
        byte[] hash = Base64.getDecoder().decode(encoded.substring(encoded.lastIndexOf('$') + 1));
        assertEquals(32, hash.length);
    }

    @Test
    void sameConfigurationDrawsADifferentSaltEachTime() {
        assertNotEquals(phc.hash(PASSWORD.toCharArray(), 64, 1, 1), phc.hash(PASSWORD.toCharArray(), 64, 1, 1));
    }

    @Test
    void argon2CliVectorIsAccepted() {
        assertTrue(phc.isValid(ARGON2_CLI_VECTOR));
    }

    @Test
    void malformedOrOutOfBoundsHashesAreRejected() {
        String argon2i = "$argon2i$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw";
        String shortSalt = "$argon2id$v=19$m=19456,t=2,p=1$c2hvcnQ$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw";
        String shortHash = "$argon2id$v=19$m=19456,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$c2hvcnRoYXNo";
        String tooMuchMemory = "$argon2id$v=19$m=262144,t=2,p=1$c29tZXNhbHQxMjM0NTY3OA$iqbHhgtqJMWWf23kIatRWniYNRyhFWif/l6I+m/2Exw";

        for (String encoded : new String[] { null, "", " ", "not-a-hash", argon2i, shortSalt, shortHash,
                tooMuchMemory }) {
            assertFalse(phc.isValid(encoded), String.valueOf(encoded));
            assertTrue(phc.parse(encoded).isEmpty(), String.valueOf(encoded));
        }
    }

    @Test
    void anotherPasswordDoesNotDeriveTheStoredHash() {
        Argon2idPhc.Parsed parsed = phc.parse(phc.hash(PASSWORD.toCharArray(), 64, 1, 1)).orElseThrow();

        byte[] derivedForOther = phc.derive("another-long-passphrase".toCharArray(), parsed);

        assertFalse(Arrays.equals(parsed.hash(), derivedForOther));
        parsed.clear();
    }

    @Test
    void costOutsideTheSupportedRangeIsRefusedWhenHashing() {
        char[] password = PASSWORD.toCharArray();

        assertThrows(IllegalArgumentException.class, () -> phc.hash(password, 64, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> phc.hash(password, 64, 1, 5));
        assertThrows(IllegalArgumentException.class, () -> phc.hash(null, 64, 1, 1));
    }

    @Test
    void unicodePasswordRoundTrips() {
        char[] password = "pássword-with-ünïcode-ok".toCharArray();
        Argon2idPhc.Parsed parsed = phc.parse(phc.hash(password, 64, 1, 1)).orElseThrow();

        assertArrayEquals(parsed.hash(), phc.derive(password, parsed));
        parsed.clear();
    }

    @Test
    void parsedHashesCompareByContentAndNeverPrintTheSaltOrTheHash() {
        Argon2idPhc.Parsed first = phc.parse(ARGON2_CLI_VECTOR).orElseThrow();
        Argon2idPhc.Parsed second = phc.parse(ARGON2_CLI_VECTOR).orElseThrow();
        Argon2idPhc.Parsed other = phc.parse(phc.hash(PASSWORD.toCharArray(), 64, 1, 1)).orElseThrow();

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, other);
        assertEquals("Parsed[memoryKb=19456, iterations=2, parallelism=1, salt=***, hash=***]", first.toString());
    }
}
