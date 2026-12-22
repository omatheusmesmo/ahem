package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

/**
 * What applying did about one account. {@code reason} says why nothing was written.
 */
public record CompositionOutcomeResponse(UUID accountId, UUID publicationId, String reason) {
}
