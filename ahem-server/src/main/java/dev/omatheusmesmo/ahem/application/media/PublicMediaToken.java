package dev.omatheusmesmo.ahem.application.media;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-SHA256 token for one asset of one owner, one publication of that owner, an expiry and an optional variant. The token is
 * {@code base64url(payload) + "." + base64url(mac)} with no padding. The payload is six lines
 * ({@code 2}, owner id, asset id, publication id, expiry epoch millis, variant or empty). A bad token needs no
 * database lookup. Signatures are compared with {@link MessageDigest#isEqual}.
 */
public final class PublicMediaToken {

    private static final int MINIMUM_KEY_CHARACTERS = 32;
    private static final int MAX_TOKEN_CHARACTERS = 4096;

    private PublicMediaToken() {
    }

    public static IllegalStateException missingKey() {
        return new IllegalStateException("ahem.public-media.signing-key is not set. It signs the public media"
                + " URLs that networks fetch. Use a long random value, for example the output of:"
                + " openssl rand -base64 32");
    }

    public static byte[] keyBytes(String configured) {
        if (configured == null || configured.isBlank()) {
            throw missingKey();
        }
        String stripped = configured.strip();
        if (stripped.length() < MINIMUM_KEY_CHARACTERS) {
            throw new IllegalStateException(
                    "ahem.public-media.signing-key is too short. Use at least 32 characters, for example the"
                            + " output of: openssl rand -base64 32");
        }
        return stripped.getBytes(StandardCharsets.UTF_8);
    }

    public static String sign(String key, UUID ownerId, UUID assetId, UUID publicationId, Instant expiresAt, String variant) {
        return sign(keyBytes(key), ownerId, assetId, publicationId, expiresAt, variant);
    }

    public static String sign(byte[] key, UUID ownerId, UUID assetId, UUID publicationId, Instant expiresAt, String variant) {
        byte[] payload = payload(ownerId, assetId, publicationId, expiresAt, variant);
        return encode(payload) + "." + encode(hmac(key, payload));
    }

    public static Optional<Claims> verify(byte[] key, String token) {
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
        return parse(payload);
    }

    public record Claims(UUID ownerId, UUID assetId, UUID publicationId, Instant expiresAt, String variant) {
    }

    private static byte[] payload(UUID ownerId, UUID assetId, UUID publicationId, Instant expiresAt, String variant) {
        String variantPart = variant == null ? "" : variant;
        String canonical = "2\n" + ownerId + "\n" + assetId + "\n" + publicationId + "\n" + expiresAt.toEpochMilli() + "\n"
                + variantPart;
        return canonical.getBytes(StandardCharsets.UTF_8);
    }

    private static Optional<Claims> parse(byte[] payload) {
        String text = new String(payload, StandardCharsets.UTF_8);
        String[] lines = text.split("\n", -1);
        if (lines.length != 6 || !"2".equals(lines[0])) {
            return Optional.empty();
        }
        try {
            UUID ownerId = UUID.fromString(lines[1]);
            UUID assetId = UUID.fromString(lines[2]);
            UUID publicationId = UUID.fromString(lines[3]);
            Instant expiresAt = Instant.ofEpochMilli(Long.parseLong(lines[4]));
            String variant = lines[5].isEmpty() ? null : lines[5];
            if (variant != null && !variant.matches("[a-z0-9]{1,32}")) {
                return Optional.empty();
            }
            return Optional.of(new Claims(ownerId, assetId, publicationId, expiresAt, variant));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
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

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] decode(String encoded) {
        byte[] decoded = Base64.getUrlDecoder().decode(encoded);
        if (!encode(decoded).equals(encoded)) {
            throw new IllegalArgumentException("Invalid Base64 URL token part");
        }
        return decoded;
    }
}
