package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

public record MediaVariant(UUID assetId, String name, String sha256, long sizeBytes, String storagePath) {

    public MediaVariant {
        Objects.requireNonNull(assetId, "assetId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(storagePath, "storagePath");
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("sizeBytes must be positive");
        }
    }
}
