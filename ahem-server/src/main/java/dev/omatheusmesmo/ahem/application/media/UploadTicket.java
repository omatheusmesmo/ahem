package dev.omatheusmesmo.ahem.application.media;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The capability to upload one file: HMAC-SHA256 signed in the wire shape of {@link SignedPayload}. The payload is six
 * lines ({@code upload-1}, owner id, sha256 in lower-case hex, size in bytes, expiry epoch millis, base64url of the
 * file name). The first line keeps a public media token, which starts with {@code 2}, from ever verifying as a ticket
 * and the reverse.
 * <p>
 * A ticket is not made single-use by state, on purpose: it binds the owner, the sha256 and the size, and storage is
 * content-addressed, so sending it twice stores nothing new.
 */
public record UploadTicket(UUID ownerId, String sha256, long sizeBytes, Instant expiresAt, String filename) {

    private static final String KIND = "upload-1";
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public String sign(byte[] key) {
        return SignedPayload.sign(key, String.join("\n", KIND, ownerId.toString(), sha256, Long.toString(sizeBytes),
                Long.toString(expiresAt.toEpochMilli()),
                SignedPayload.encode(filename.getBytes(StandardCharsets.UTF_8))));
    }

    /** The claims of a ticket with a good signature. The caller checks the expiry. */
    public static Optional<UploadTicket> verify(byte[] key, String token) {
        return SignedPayload.verify(key, token).flatMap(UploadTicket::parse);
    }

    public boolean expiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }

    private static Optional<UploadTicket> parse(String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length != 6 || !KIND.equals(lines[0]) || !SHA256.matcher(lines[2]).matches()) {
            return Optional.empty();
        }
        try {
            long sizeBytes = Long.parseLong(lines[3]);
            if (sizeBytes <= 0) {
                return Optional.empty();
            }
            return Optional.of(new UploadTicket(UUID.fromString(lines[1]), lines[2], sizeBytes,
                    Instant.ofEpochMilli(Long.parseLong(lines[4])),
                    new String(SignedPayload.decode(lines[5]), StandardCharsets.UTF_8)));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
