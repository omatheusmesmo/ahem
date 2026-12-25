package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A connected social account as returned by the accounts API. Credentials are never exposed.
 *
 * @param longPosts whether the account may write X posts longer than 280 characters (X Premium), as X said
 *        when the account was last connected
 */
public record AccountResponse(
        UUID id,
        String network,
        String externalId,
        String handle,
        String displayName,
        String status,
        Instant createdAt,
        Instant updatedAt,
        Boolean longPosts) {
}
