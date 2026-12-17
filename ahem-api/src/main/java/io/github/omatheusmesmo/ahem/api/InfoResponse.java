package io.github.omatheusmesmo.ahem.api;

import java.time.Instant;

/**
 * Body of {@code GET /api/v1/info}.
 *
 * @param name application name
 * @param version application version
 * @param buildTime instant at which the artifact was built
 */
public record InfoResponse(String name, String version, Instant buildTime) {
}
