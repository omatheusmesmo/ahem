package dev.omatheusmesmo.ahem.application.media;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The wire shape of the signed capability URLs: {@code base64url(payload) + "." + base64url(mac)} with no padding,
 * HMAC-SHA256 over the payload. Signatures are compared with {@link MessageDigest#isEqual}, and a malformed token
 * costs one comparison like a well formed one. Every kind of payload starts with its own first line, so that a
 * token of one kind never verifies as another.
 */
final class SignedPayload {

    private static final int MAX_TOKEN_CHARACTERS = 4096;

    private SignedPayload() {
    }

    static String sign(byte[] key, String payload) {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        return encode(bytes) + "." + encode(hmac(key, bytes));
    }

    static Optional<String> verify(byte[] key, String token) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_CHARACTERS) {
            dummyCompare(key);
            return Optional.empty();
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot != token.lastIndexOf('.')) {
            dummyCompare(key);
            return Optional.empty();
        }
        byte[] payload;
        byte[] presented;
        try {
            payload = decode(token.substring(0, dot));
            presented = decode(token.substring(dot + 1));
        } catch (IllegalArgumentException invalid) {
            dummyCompare(key);
            return Optional.empty();
        }
        if (!macMatches(key, payload, presented)) {
            return Optional.empty();
        }
        return Optional.of(new String(payload, StandardCharsets.UTF_8));
    }

    static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] decode(String encoded) {
        byte[] decoded = Base64.getUrlDecoder().decode(encoded);
        if (!encode(decoded).equals(encoded)) {
            throw new IllegalArgumentException("Invalid Base64 URL token part");
        }
        return decoded;
    }

    private static boolean macMatches(byte[] key, byte[] payload, byte[] presented) {
        byte[] expected = hmac(key, payload);
        byte[] compare = new byte[expected.length];
        boolean sameLength = presented != null && presented.length == expected.length;
        if (sameLength) {
            System.arraycopy(presented, 0, compare, 0, presented.length);
        }
        boolean sameContent = MessageDigest.isEqual(expected, compare);
        return sameLength && sameContent;
    }

    private static void dummyCompare(byte[] key) {
        macMatches(key, new byte[] { 0 }, new byte[0]);
    }

    private static byte[] hmac(byte[] key, byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("HmacSHA256 is unavailable", failure);
        }
    }
}
