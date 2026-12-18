package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Reference to a stored {@link MediaAsset} attached to one {@link PublicationItem}.
 */
public record PublicationItemMedia(UUID mediaAssetId, int position, MediaRole role) {

    public PublicationItemMedia {
        Objects.requireNonNull(mediaAssetId, "mediaAssetId");
        Objects.requireNonNull(role, "role");
        if (position < 0) {
            throw new DomainException("Media position starts at 0, got " + position);
        }
    }
}
