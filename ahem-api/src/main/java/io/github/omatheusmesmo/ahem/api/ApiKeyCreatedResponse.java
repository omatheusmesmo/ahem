package io.github.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Body of a successful {@code POST /api/v1/api-keys}.
 *
 * @param key the API key. This is the only time it is shown: the server stores only its hash
 */
public record ApiKeyCreatedResponse(UUID id, String name, String prefix, Set<String> roles, Instant createdAt,
        String key) {
}
