package dev.omatheusmesmo.ahem.api;

import java.time.Instant;

/**
 * Body of {@code GET /api/v1/info}.
 *
 * @param name application name
 * @param version application version
 * @param buildTime instant at which the artifact was built
 * @param commit source commit revision built into this artifact
 * @param sourceUrl URL where the corresponding source code is published
 */
public record InfoResponse(String name, String version, Instant buildTime, String commit, String sourceUrl) {
}
