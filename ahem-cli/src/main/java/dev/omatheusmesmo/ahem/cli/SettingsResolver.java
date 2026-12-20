package dev.omatheusmesmo.ahem.cli;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class SettingsResolver {

    private final CliConfig config;
    private final SettingsStore store;

    public SettingsResolver(CliConfig config, SettingsStore store) {
        this.config = config;
        this.store = store;
    }

    public Settings resolve(String serverFlag, String apiKeyFlag) {
        StoredSettings stored = store.read().orElse(new StoredSettings(null, null));
        String server = firstPresent(serverFlag, System.getenv("AHEM_SERVER"), stored.server(), config.server());
        String apiKey = firstPresent(apiKeyFlag, System.getenv("AHEM_API_KEY"), stored.apiKey(), null);
        return new Settings(stripTrailingSlash(server), apiKey);
    }

    private static String firstPresent(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String stripTrailingSlash(String server) {
        return server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
    }
}
