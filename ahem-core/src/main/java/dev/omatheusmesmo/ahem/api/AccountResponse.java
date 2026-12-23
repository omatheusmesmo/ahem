package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A connected social account as returned by the accounts API. Credentials are never exposed.
 */
public record AccountResponse(
        UUID id,
        String network,
        String externalId,
        String handle,
        String displayName,
        String status,
        Instant createdAt,
        Instant updatedAt) {
}
