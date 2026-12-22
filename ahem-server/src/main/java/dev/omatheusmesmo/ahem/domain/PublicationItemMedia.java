package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Reference to a stored {@link MediaAsset} attached to one {@link PublicationItem}. The alternative text
 * describes one image of a LinkedIn post.
 */
public record PublicationItemMedia(UUID mediaAssetId, int position, MediaRole role, String altText) {

    public PublicationItemMedia {
        Objects.requireNonNull(mediaAssetId, "mediaAssetId");
        Objects.requireNonNull(role, "role");
        if (position < 0) {
            throw new DomainException("Media position starts at 0, got " + position);
        }
        altText = altText == null || altText.isBlank() ? null : altText;
    }

    public PublicationItemMedia(UUID mediaAssetId, int position, MediaRole role) {
        this(mediaAssetId, position, role, null);
    }
}
