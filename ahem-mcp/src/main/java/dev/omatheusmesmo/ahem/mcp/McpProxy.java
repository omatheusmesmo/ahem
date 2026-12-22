package dev.omatheusmesmo.ahem.mcp;

import java.time.Duration;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.client.ProxyCredentials;
import dev.omatheusmesmo.ahem.client.ProxyEnvironment;
import dev.omatheusmesmo.ahem.client.TokenCommandSpec;
import io.quarkus.runtime.Startup;

/**
 * The proxy credentials of the connection to the Ahem server, checked at startup. Header values come
 * from the environment variables named after the headers or from their {@code _FILE} form.
 */
@Startup
@ApplicationScoped
public class McpProxy {

    private final ProxyCredentials credentials;

    McpProxy(McpConfig config) {
        McpConfig.Proxy proxy = config.proxy();
        TokenCommandSpec tokenCommand = null;
        if (proxy.tokenHeader().isPresent() || proxy.tokenCommand().isPresent()) {
            tokenCommand = new TokenCommandSpec(
                    proxy.tokenHeader().orElse(null),
                    proxy.tokenCommand().orElse(List.of()),
                    proxy.tokenTimeoutSeconds().map(Duration::ofSeconds).orElse(null));
        }
        this.credentials = ProxyCredentials.load(
                ProxyEnvironment.headerReferences(proxy.headers().orElse(List.of())), tokenCommand, System::getenv);
    }

    ProxyCredentials credentials() {
        return credentials;
    }
}
