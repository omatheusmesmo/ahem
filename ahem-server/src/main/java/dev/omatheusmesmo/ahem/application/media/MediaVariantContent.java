package dev.omatheusmesmo.ahem.application.media;

import java.nio.file.Path;

public record MediaVariantContent(String contentType, String sha256, long sizeBytes, Path file) {
}
