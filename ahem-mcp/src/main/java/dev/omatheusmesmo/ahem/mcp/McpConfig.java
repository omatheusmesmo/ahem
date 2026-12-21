package dev.omatheusmesmo.ahem.mcp;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.mcp")
public interface McpConfig {

    String serverUrl();

    Optional<String> publicBaseUrl();

    @WithDefault("false")
    boolean allowApproval();
}
