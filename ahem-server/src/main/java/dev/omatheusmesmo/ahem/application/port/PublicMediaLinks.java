package dev.omatheusmesmo.ahem.application.port;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Signed, expiring URLs for networks that download media themselves (Instagram). A bad token is
 * rejected from the signature alone. The file is streamed only while the publication is
 * {@code PUBLISHING} and still references the asset.
 */
public interface PublicMediaLinks {

    /**
     * @param ttl lifetime of the link, or {@code null} to use {@code ahem.public-media.ttl}
     */
    IssuedPublicLink issue(UUID ownerId, UUID assetId, UUID publicationId, Duration ttl);

    /**
     * @param variant derived file name such as {@code jpeg} ({@link #issue(UUID, UUID, Duration)}
     *        passes none), carried inside the signed payload. The original is served when this is
     *        {@code null} or blank.
     */
    IssuedPublicLink issue(UUID ownerId, UUID assetId, UUID publicationId, Duration ttl, String variant);

    /**
     * @param clientAddress requester address written to the access log with the asset id. The token
     *        is never logged.
     */
    Optional<ServedPublicMedia> open(String token, String clientAddress);

    /**
     * Whether no file of this publication was requested, as far as this instance can tell since {@code since}.
     * {@code false} when it cannot tell, for example because it started after {@code since}.
     */
    boolean neverRequested(UUID publicationId, Instant since);

    /**
     * Checks the signature and the expiry of a token only. It reads no database row and no file, so it is
     * safe on the event loop, where the pre-authentication rate limit runs. A token of a publication that is
     * no longer {@code PUBLISHING} is still valid here and is answered by {@link #open(String, String)}.
     */
    boolean isValid(String token);

    record IssuedPublicLink(URI url, Instant expiresAt) {
    }

    record ServedPublicMedia(Path file, String contentType, long sizeBytes) {
    }
}
