package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

public record KitImportLink(
        UUID id,
        UUID seriesId,
        String postKitFolder,
        String publicationKitFolder,
        UUID postId,
        UUID publicationId) {

    public KitImportLink {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(seriesId, "seriesId");
        Objects.requireNonNull(postKitFolder, "postKitFolder");
        Objects.requireNonNull(publicationKitFolder, "publicationKitFolder");
        Objects.requireNonNull(postId, "postId");
        Objects.requireNonNull(publicationId, "publicationId");
    }
}
