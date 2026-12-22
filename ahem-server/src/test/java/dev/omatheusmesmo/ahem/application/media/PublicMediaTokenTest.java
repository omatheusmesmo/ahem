package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

class PublicMediaTokenTest {

    private static final String KEY = "test-only-public-media-signing-key";

    @Test
    void roundTripKeepsTheSignedClaims() {
        UUID ownerId = UUID.randomUUID();
        UUID assetId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        Instant expiresAt = Instant.parse("2026-06-01T12:15:00Z");

        String token = PublicMediaToken.sign(KEY, ownerId, assetId, publicationId, expiresAt, "jpeg");
        PublicMediaToken.Claims claims = PublicMediaToken.verify(PublicMediaToken.keyBytes(KEY), token).orElseThrow();

        assertEquals(ownerId, claims.ownerId());
        assertEquals(assetId, claims.assetId());
        assertEquals(publicationId, claims.publicationId());
        assertEquals(expiresAt, claims.expiresAt());
        assertEquals("jpeg", claims.variant());
        assertFalse(token.contains(assetId.toString()));
    }

    @Test
    void tamperedPayloadOrMacIsRejectedWithoutADatabase() {
        UUID ownerId = UUID.randomUUID();
        UUID assetId = UUID.randomUUID();
        UUID publicationId = UUID.randomUUID();
        String token = PublicMediaToken.sign(KEY, ownerId, assetId, publicationId, Instant.parse("2026-06-01T12:15:00Z"), null);
        byte[] key = PublicMediaToken.keyBytes(KEY);

        assertTrue(PublicMediaToken.verify(key, token).isPresent());
        assertTrue(PublicMediaToken.verify(key, flip(token)).isEmpty());
        assertTrue(PublicMediaToken.verify(key, token + "x").isEmpty());
        assertTrue(PublicMediaToken.verify(key, assetId.toString()).isEmpty());
        assertTrue(PublicMediaToken.verify(key, "").isEmpty());
    }

    @Test
    void aCorrectlySignedTokenOfTheFormerVersionIsRefused() throws GeneralSecurityException {
        byte[] key = PublicMediaToken.keyBytes(KEY);
        byte[] payload = ("1\n" + UUID.randomUUID() + "\n" + UUID.randomUUID() + "\n4102444800000\n")
                .getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();

        String token = encoder.encodeToString(payload) + "." + encoder.encodeToString(mac.doFinal(payload));

        assertTrue(PublicMediaToken.verify(key, token).isEmpty());
    }

    @Test
    void nonCanonicalBase64UrlTrailingBitsAreRejected() {
        String token = PublicMediaToken.sign(KEY, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                Instant.parse("2026-06-01T12:15:00Z"), null);
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        int lastCharacterIndex = alphabet.indexOf(token.charAt(token.length() - 1));
        String nonCanonical = token.substring(0, token.length() - 1)
                + alphabet.charAt(lastCharacterIndex | 1);

        assertTrue(PublicMediaToken.verify(PublicMediaToken.keyBytes(KEY), nonCanonical).isEmpty());
    }

    @Test
    void missingOrShortKeyFailsWithoutEchoingTheValue() {
        String secret = "short-secret-do-not-echo";
        IllegalStateException missing = assertThrows(IllegalStateException.class, () -> PublicMediaToken.keyBytes(" "));
        IllegalStateException shortKey = assertThrows(IllegalStateException.class,
                () -> PublicMediaToken.keyBytes(secret));

        assertTrue(missing.getMessage().contains("ahem.public-media.signing-key"));
        assertTrue(shortKey.getMessage().contains("ahem.public-media.signing-key"));
        assertFalse(shortKey.getMessage().contains(secret));
        assertFalse(missing.getMessage().contains(secret));
    }

    @Test
    void httpsWarningMentionsTheNetworkAndStaysQuietOtherwise() {
        assertFalse(PublicMediaReadiness.https("http://localhost:8080"));
        assertTrue(PublicMediaReadiness.https("https://ahem.example"));
        assertTrue(PublicMediaReadiness.https("HTTPS://ahem.example/base"));
        assertFalse(PublicMediaReadiness.https("not a url"));

        String warning = PublicMediaReadiness.warning(List.of("instagram"), "http://media.example").orElseThrow();
        assertTrue(warning.contains("instagram"));
        assertTrue(warning.contains("https"));
        assertTrue(PublicMediaReadiness.warning(List.of(), "http://media.example").isEmpty());
        assertTrue(PublicMediaReadiness.warning(List.of("instagram"), "https://media.example").isEmpty());
    }

    private static String flip(String token) {
        int macStart = token.indexOf('.') + 1;
        char first = token.charAt(macStart);
        char replacement = first == 'A' ? 'B' : 'A';
        return token.substring(0, macStart) + replacement + token.substring(macStart + 1);
    }
}
