package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

public record KitImportPublicationResult(
        UUID publicationId,
        String postKitFolder,
        String publicationKitFolder,
        String format,
        boolean aiGenerated,
        Boolean madeForKids) {
}
