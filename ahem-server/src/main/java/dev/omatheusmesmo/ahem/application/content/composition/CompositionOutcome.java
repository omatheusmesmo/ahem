package dev.omatheusmesmo.ahem.application.content.composition;

import java.util.UUID;

/**
 * What applying did about one account. {@code publicationId} is {@code null} when there is none and
 * {@code reason} when the publication was written.
 */
public record CompositionOutcome(UUID accountId, UUID publicationId, String reason) {
}
