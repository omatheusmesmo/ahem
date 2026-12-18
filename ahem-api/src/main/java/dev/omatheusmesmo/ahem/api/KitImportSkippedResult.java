package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

public record KitImportSkippedResult(
        UUID publicationId,
        String postKitFolder,
        String publicationKitFolder,
        String reason) {
}
