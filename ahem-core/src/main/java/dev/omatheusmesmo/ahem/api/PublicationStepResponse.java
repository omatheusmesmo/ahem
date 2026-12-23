package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Execution step summary included in publication detail responses.
 */
public record PublicationStepResponse(
        UUID id,
        int position,
        String action,
        String status,
        String externalRef,
        int attempts,
        int waitCount,
        Instant nextAttemptAt,
        String lastError,
        Instant updatedAt) {
}
