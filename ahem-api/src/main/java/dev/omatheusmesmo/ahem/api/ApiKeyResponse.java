package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * An API key as listed by {@code GET /api/v1/api-keys}. The key itself is never returned again after creation.
 *
 * @param prefix first characters of the key, enough to recognise it
 * @param lastUsedAt last time the key authenticated a request, with a resolution of about a minute
 * @param expiresAt optional expiration timestamp
 * @param revokedAt when the key was revoked, absent while it is valid
 */
public record ApiKeyResponse(
        UUID id,
        String name,
        String prefix,
        Set<String> roles,
        Instant createdAt,
        Instant lastUsedAt,
        Instant expiresAt,
        Instant revokedAt) {
}
