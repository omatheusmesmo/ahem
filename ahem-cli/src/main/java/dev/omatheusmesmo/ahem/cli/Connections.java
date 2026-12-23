package dev.omatheusmesmo.ahem.cli;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.cli.StoredProxy.StoredTokenCommand;
import dev.omatheusmesmo.ahem.client.HeaderReference;
import dev.omatheusmesmo.ahem.client.Origins;
import dev.omatheusmesmo.ahem.client.ProxyConfigurationException;
import dev.omatheusmesmo.ahem.client.ProxyCredentials;
import dev.omatheusmesmo.ahem.client.ProxyEnvironment;
import dev.omatheusmesmo.ahem.client.TokenCommandSpec;
import io.quarkus.arc.Unremovable;

/**
 * Builds the proxy credentials from the configuration file and the environment, where the environment
 * adds headers and replaces the token command. The same settings give the same instance, so the token
 * command runs once per process.
 */
@ApplicationScoped
@Unremovable
public class Connections {

    private final SettingsStore store;
    private final CliConfig config;
    private List<HeaderReference> references;
    private TokenCommandSpec tokenCommand;
    private ProxyCredentials credentials;

    public Connections(SettingsStore store, CliConfig config) {
        this.store = store;
        this.config = config;
    }

    public synchronized ServerConnection open(Settings settings) throws CliException {
        store.requireReadable();
        StoredProxy stored = proxyOf(settings);
        try {
            List<HeaderReference> wanted = new ArrayList<>(fromFile(stored));
            wanted.addAll(ProxyEnvironment.headerReferences(System::getenv));
            TokenCommandSpec wantedCommand = ProxyEnvironment.tokenCommand(System::getenv)
                    .orElseGet(() -> fromFile(stored == null ? null : stored.tokenCommand()));
            if (credentials == null || wantedCommand == null || !wanted.equals(references)
                    || !wantedCommand.equals(tokenCommand)) {
                credentials = ProxyCredentials.load(wanted, wantedCommand, System::getenv);
                references = wanted;
                tokenCommand = wantedCommand;
            }
        } catch (ProxyConfigurationException invalid) {
            throw CliException.usage(invalid.getMessage());
        }
        return new ServerConnection(settings.server(), credentials, settings.verbose());
    }

    /**
     * The {@code proxy} section belongs to the server of the configuration file: a profile on another origin does not
     * get those credentials.
     */
    private StoredProxy proxyOf(Settings settings) {
        StoredSettings file = store.read().orElse(StoredSettings.empty());
        if (settings.profile() == null) {
            return file.proxy();
        }
        String own = file.server() != null && !file.server().isBlank() ? file.server()
                : Objects.requireNonNullElse(System.getenv("AHEM_SERVER"), config.server());
        try {
            return Origins.same(URI.create(own), URI.create(settings.server())) ? file.proxy() : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static List<HeaderReference> fromFile(StoredProxy stored) {
        if (stored == null || stored.headers() == null) {
            return List.of();
        }
        return stored.headers().stream()
                .map(header -> header == null ? null : new HeaderReference(header.name(), header.env(), header.file()))
                .toList();
    }

    private static TokenCommandSpec fromFile(StoredTokenCommand stored) {
        if (stored == null) {
            return null;
        }
        Duration timeout = stored.timeoutSeconds() == null ? null : Duration.ofSeconds(stored.timeoutSeconds());
        return new TokenCommandSpec(stored.header(), stored.command(), timeout);
    }
}
