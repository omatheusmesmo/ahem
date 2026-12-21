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
        StoredSettings stored = store.read().orElse(StoredSettings.empty());
        String server = firstPresent(serverFlag, System.getenv("AHEM_SERVER"), stored.server(), config.server());
        String apiKey = firstPresent(apiKeyFlag, System.getenv("AHEM_API_KEY"), stored.apiKey(), null);
        return new Settings(stripTrailingSlash(server), apiKey);
    }

    public String resolveOutput(String outputFlag) {
        StoredSettings stored = store.read().orElse(StoredSettings.empty());
        return firstPresent(outputFlag, System.getenv("AHEM_OUTPUT"), stored.output(), "json");
    }

    public boolean resolvePretty(boolean prettyFlag) {
        if (prettyFlag) {
            return true;
        }
        StoredSettings stored = store.read().orElse(StoredSettings.empty());
        return Boolean.TRUE.equals(stored.pretty());
    }

    public boolean resolveNoColor(boolean noColorFlag) {
        if (noColorFlag) {
            return true;
        }
        String env = System.getenv("NO_COLOR");
        if (env != null && !env.isBlank()) {
            return true;
        }
        StoredSettings stored = store.read().orElse(StoredSettings.empty());
        return Boolean.TRUE.equals(stored.noColor());
    }

    public String resolveDefaultSeries(String seriesFlag) {
        StoredSettings stored = store.read().orElse(StoredSettings.empty());
        return firstPresent(seriesFlag, System.getenv("AHEM_SERIES"), stored.defaultSeries(), null);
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
