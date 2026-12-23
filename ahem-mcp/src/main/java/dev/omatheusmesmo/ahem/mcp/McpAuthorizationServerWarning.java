package dev.omatheusmesmo.ahem.mcp;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import io.quarkus.runtime.StartupEvent;

/** Says at startup when the announced authorization server looks unusable for an OAuth sign-in. */
@ApplicationScoped
public class McpAuthorizationServerWarning {

    private static final Logger LOG = Logger.getLogger(McpAuthorizationServerWarning.class);

    private final McpConfig config;

    McpAuthorizationServerWarning(McpConfig config) {
        this.config = config;
    }

    void warnAtStartup(@Observes StartupEvent event) {
        warning(config.serverUrl()).ifPresent(LOG::warn);
    }

    static Optional<String> warning(String serverUrl) {
        List<String> reasons = new ArrayList<>();
        try {
            URI uri = new URI(serverUrl.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                reasons.add("it is not an https address");
            }
            if (isSingleLabelName(uri.getHost())) {
                reasons.add("its host name has no dot, so it may resolve only inside a container network");
            }
        } catch (URISyntaxException invalid) {
            reasons.add("it is not a valid URL");
        }
        if (reasons.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("OAuth sign-in may fail: AHEM_MCP_SERVER_URL is announced to MCP clients as the "
                + "authorization server, but " + String.join(" and ", reasons)
                + ". Set it to the public address of Ahem, and AHEM_MCP_API_URL to the address this process calls.");
    }

    private static boolean isSingleLabelName(String host) {
        return host != null && !host.contains(".") && !host.contains(":") && !"localhost".equalsIgnoreCase(host);
    }
}
