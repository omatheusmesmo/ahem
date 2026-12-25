package dev.omatheusmesmo.ahem.cli;

import java.time.Instant;
import java.time.format.DateTimeParseException;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.cli.Settings.AuthMode;
import dev.omatheusmesmo.ahem.cli.Settings.OAuthSession;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class SettingsResolver {

    private final CliConfig config;
    private final SettingsStore store;
    private final ProfileStore profiles;

    public SettingsResolver(CliConfig config, SettingsStore store, ProfileStore profiles) {
        this.config = config;
        this.store = store;
        this.profiles = profiles;
    }

    /**
     * The credential a command acts with. A selected profile, from {@code --profile} or {@code AHEM_PROFILE}, never
     * falls back to another account: only the {@code --server} and {@code --api-key} flags go before it.
     */
    public Settings resolve(String serverFlag, String apiKeyFlag, String profileFlag) throws CliException {
        if (profileFlag != null && profileFlag.isBlank()) {
            throw CliException.usage("--profile needs a name");
        }
        String name = firstPresent(profileFlag, System.getenv("AHEM_PROFILE"));
        if (name == null) {
            return resolveDefault(serverFlag, apiKeyFlag);
        }
        StoredProfile profile = profiles.find(name).orElseThrow(() -> CliException.usage(
                "There is no profile " + name + " in " + profiles.file()));
        String server = firstPresent(serverFlag, profile.server());
        if (server == null) {
            throw CliException.usage("Profile " + name + " has no server");
        }
        String apiKey = firstPresent(apiKeyFlag);
        if (apiKey == null) {
            apiKey = ProfileKey.read(profile, System::getenv);
        }
        return new Settings(stripTrailingSlash(server), apiKey, AuthMode.API_KEY, null, false, name);
    }

    /** The default account: flags, then environment variables, then the configuration file. */
    public Settings resolveDefault(String serverFlag, String apiKeyFlag) {
        StoredSettings stored = store.read().orElse(StoredSettings.empty());
        String server = stripTrailingSlash(
                firstPresent(serverFlag, System.getenv("AHEM_SERVER"), stored.server(), config.server()));
        String explicitApiKey = firstPresent(apiKeyFlag, System.getenv("AHEM_API_KEY"));
        if (explicitApiKey != null) {
            return new Settings(server, explicitApiKey, AuthMode.API_KEY, null);
        }
        OAuthSession oauth = oauthSession(stored);
        if (oauth != null) {
            return new Settings(server, oauth.accessToken(), AuthMode.OAUTH, oauth);
        }
        String storedApiKey = firstPresent(stored.apiKey());
        if (storedApiKey != null) {
            return new Settings(server, storedApiKey, AuthMode.API_KEY, null);
        }
        return new Settings(server, null, AuthMode.NONE, null);
    }

    /** The OAuth session kept in the configuration file, or null when there is none. */
    static OAuthSession oauthSession(StoredSettings stored) {
        String accessToken = firstPresent(stored.accessToken());
        String refreshToken = firstPresent(stored.refreshToken());
        if (accessToken == null && refreshToken == null) {
            return null;
        }
        return new OAuthSession(accessToken, refreshToken, parseInstant(stored.expiresAt()),
                firstPresent(stored.clientId()), firstPresent(stored.role()));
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

    private static Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.strip());
        } catch (DateTimeParseException ignored) {
            return null;
        }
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
