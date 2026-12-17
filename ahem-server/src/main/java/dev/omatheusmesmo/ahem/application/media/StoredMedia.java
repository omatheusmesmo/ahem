package dev.omatheusmesmo.ahem.application.media;

import java.nio.file.Path;
import java.util.Objects;

public record StoredMedia(String sha256, long sizeBytes, String storagePath, Path absolutePath) {

    public StoredMedia {
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(storagePath, "storagePath");
        Objects.requireNonNull(absolutePath, "absolutePath");
    }
}
