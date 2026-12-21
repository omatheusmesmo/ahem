package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.OptionalLong;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TotpCodecTest {

    private static final byte[] RFC6238_SHA1_SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @ParameterizedTest
    @CsvSource({
            "59, 94287082",
            "1111111109, 07081804",
            "1111111111, 14050471",
            "1234567890, 89005924",
            "2000000000, 69279037",
            "20000000000, 65353130"
    })
    void matchesRfc6238AppendixBSha1TestVectors(long epochSeconds, String expectedEightDigits) {
        long step = Math.floorDiv(epochSeconds, 30L);
        assertEquals(expectedEightDigits, TotpCodec.generateCodeForStep(RFC6238_SHA1_SECRET, step, 8));
        assertEquals(expectedEightDigits.substring(2),
                TotpCodec.generateCode(RFC6238_SHA1_SECRET, Instant.ofEpochSecond(epochSeconds)));
    }

    @Test
    void allowsOneStepClockSkewAndRejectsReplay() {
        Instant now = Instant.ofEpochSecond(1_700_000_010L);
        long step = TotpCodec.timeStep(now);
        String prevCode = TotpCodec.generateCodeForStep(RFC6238_SHA1_SECRET, step - 1, 6);
        String currCode = TotpCodec.generateCodeForStep(RFC6238_SHA1_SECRET, step, 6);
        String nextCode = TotpCodec.generateCodeForStep(RFC6238_SHA1_SECRET, step + 1, 6);
        String farCode = TotpCodec.generateCodeForStep(RFC6238_SHA1_SECRET, step + 2, 6);

        OptionalLong acceptedPrev = TotpCodec.verify(RFC6238_SHA1_SECRET, prevCode, now, null);
        assertEquals(OptionalLong.of(step - 1), acceptedPrev);

        assertTrue(TotpCodec.verify(RFC6238_SHA1_SECRET, prevCode, now, step - 1).isEmpty());

        OptionalLong acceptedCurr = TotpCodec.verify(RFC6238_SHA1_SECRET, currCode, now, step - 1);
        assertEquals(OptionalLong.of(step), acceptedCurr);

        assertTrue(TotpCodec.verify(RFC6238_SHA1_SECRET, currCode, now, step).isEmpty());
        assertTrue(TotpCodec.verify(RFC6238_SHA1_SECRET, prevCode, now, step).isEmpty());

        OptionalLong acceptedNext = TotpCodec.verify(RFC6238_SHA1_SECRET, nextCode, now, step);
        assertEquals(OptionalLong.of(step + 1), acceptedNext);

        assertTrue(TotpCodec.verify(RFC6238_SHA1_SECRET, farCode, now, null).isEmpty());
    }

    @Test
    void base32RoundTripAndOtpauthUri() {
        String encoded = TotpCodec.encodeBase32(RFC6238_SHA1_SECRET);
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", encoded);
        assertArrayEquals(RFC6238_SHA1_SECRET, TotpCodec.decodeBase32(encoded));

        String uri = TotpCodec.otpauthUri("Ahem", "admin", encoded);
        assertEquals(
                "otpauth://totp/Ahem:admin?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Ahem&algorithm=SHA1&digits=6&period=30",
                uri);
    }
}
