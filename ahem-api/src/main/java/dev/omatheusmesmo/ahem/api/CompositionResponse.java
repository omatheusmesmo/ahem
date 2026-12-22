package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

/**
 * The stored composition of a post. The targets have the shape they are saved with.
 */
public record CompositionResponse(
        UUID postId,
        String title,
        String body,
        boolean aiGenerated,
        List<UUID> media,
        List<CompositionTargetRequest> targets,
        long revision) {
}
