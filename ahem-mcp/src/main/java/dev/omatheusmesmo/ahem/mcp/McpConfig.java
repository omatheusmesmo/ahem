package dev.omatheusmesmo.ahem.mcp;

import java.util.List;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.mcp")
public interface McpConfig {

    /** The address of the Ahem server announced to OAuth clients as the authorization server. */
    String serverUrl();

    /** The address this process calls; the same as {@link #serverUrl()} unless set apart. */
    String apiUrl();

    Optional<String> publicBaseUrl();

    @WithDefault("false")
    boolean allowApproval();

    Proxy proxy();

    /** What a proxy in front of the server wants; header values are not configuration keys. */
    interface Proxy {

        Optional<List<String>> headers();

        Optional<String> tokenHeader();

        Optional<List<String>> tokenCommand();

        Optional<Long> tokenTimeoutSeconds();
    }
}
