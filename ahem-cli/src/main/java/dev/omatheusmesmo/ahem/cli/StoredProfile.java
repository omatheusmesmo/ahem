package dev.omatheusmesmo.ahem.cli;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

/**
 * A named account on a server. It names where the API key lives, an environment variable or a file, and never
 * holds the key itself.
 */
@JqMapped
public record StoredProfile(String name, String server, String apiKeyEnv, String apiKeyFile) {
}
