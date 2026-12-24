package dev.omatheusmesmo.ahem.api;

import java.time.Instant;

/**
 * A developer app of the caller, without its secret.
 */
public record NetworkAppResponse(String network, String clientId, String configurationId, Instant createdAt,
        Instant updatedAt) {
}
