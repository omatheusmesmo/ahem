package dev.omatheusmesmo.ahem.mcp;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.mcp")
public interface McpConfig {

    String serverUrl();

    @WithDefault("false")
    boolean allowApproval();
}
