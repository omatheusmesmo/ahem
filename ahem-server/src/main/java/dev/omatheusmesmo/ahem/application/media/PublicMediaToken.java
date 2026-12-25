package dev.omatheusmesmo.ahem.application.media;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * HMAC-SHA256 token for one asset of one owner, one publication of that owner, an expiry and an optional variant, in
 * the wire shape of {@link SignedPayload}. The payload is six lines ({@code 2}, owner id, asset id, publication id,
 * expiry epoch millis, variant or empty). A bad token needs no database lookup.
 */
public final class PublicMediaToken {

    private static final int MINIMUM_KEY_CHARACTERS = 32;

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
        return SignedPayload.sign(key, payload(ownerId, assetId, publicationId, expiresAt, variant));
    }

    public static Optional<Claims> verify(byte[] key, String token) {
        return SignedPayload.verify(key, token).flatMap(PublicMediaToken::parse);
    }

    public record Claims(UUID ownerId, UUID assetId, UUID publicationId, Instant expiresAt, String variant) {
    }

    private static String payload(UUID ownerId, UUID assetId, UUID publicationId, Instant expiresAt, String variant) {
        String variantPart = variant == null ? "" : variant;
        return "2\n" + ownerId + "\n" + assetId + "\n" + publicationId + "\n" + expiresAt.toEpochMilli() + "\n"
                + variantPart;
    }

    private static Optional<Claims> parse(String text) {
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
}
