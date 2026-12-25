package dev.omatheusmesmo.ahem.application.oauth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig.NetworkClientConfig;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Validates and resolves per-network OAuth client credentials without ever surfacing secret values
 * in error messages.
 */
public final class NetworkClientSettings {

    private NetworkClientSettings() {
    }

    public static String slug(Network network) {
        return network.name().toLowerCase(Locale.ROOT);
    }

    /** The redirect URL that a developer app has to register for this network. */
    public static String callbackUrl(OAuthConfig config, Network network) {
        return publicBaseUrl(config) + "/oauth/callback/" + slug(network);
    }

    /** The address of this instance, without a trailing slash. */
    public static String publicBaseUrl(OAuthConfig config) {
        String base = config.publicBaseUrl().strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    public static boolean isEnabled(OAuthConfig config, Network network) {
        return findConfig(config, network).map(NetworkClientConfig::enabled).orElse(false);
    }

    public static boolean isSharedAppEnabled(OAuthConfig config, Network network) {
        return findConfig(config, network).map(client -> client.sharedApp().enabled()).orElse(false);
    }

    public static boolean isConfigured(OAuthConfig config, Network network) {
        return findConfig(config, network)
                .filter(NetworkClientConfig::enabled)
                .filter(c -> c.clientId().isPresent() && !c.clientId().get().isBlank())
                .filter(c -> c.clientSecret().isPresent() && !c.clientSecret().get().isBlank())
                .isPresent();
    }

    /** What is absent from the configuration of a network, in the order an operator sets it. */
    public static List<Setting> missingSettings(OAuthConfig config, Network network) {
        NetworkClientConfig client = findConfig(config, network).orElse(null);
        List<Setting> missing = new ArrayList<>();
        if (client == null || !client.enabled()) {
            missing.add(Setting.ENABLED);
        }
        if (client == null || value(client.clientId()) == null) {
            missing.add(Setting.CLIENT_ID);
        }
        if (client == null || value(client.clientSecret()) == null) {
            missing.add(Setting.CLIENT_SECRET);
        }
        return missing;
    }

    public static ResolvedClientCredentials requireConfigured(OAuthConfig config, Network network) {
        String slug = slug(network);
        List<Setting> missing = missingSettings(config, network);
        if (!missing.isEmpty()) {
            String properties = missing.stream()
                    .map(setting -> "ahem.networks." + slug + "." + setting.property())
                    .collect(Collectors.joining(", "));
            throw new NetworkNotConfiguredException(network,
                    "Network " + slug + " is not configured; set: " + properties);
        }
        NetworkClientConfig client = findConfig(config, network).orElseThrow();
        return new ResolvedClientCredentials(value(client.clientId()), Secret.of(value(client.clientSecret())),
                true, value(client.configurationId()));
    }

    private static String value(Optional<String> configured) {
        return configured.map(String::strip).filter(v -> !v.isEmpty()).orElse(null);
    }

    private static Optional<NetworkClientConfig> findConfig(OAuthConfig config, Network network) {
        String slug = slug(network);
        Map<String, NetworkClientConfig> networks = config.networks();
        NetworkClientConfig direct = networks.get(slug);
        if (direct != null) {
            return Optional.of(direct);
        }
        for (Map.Entry<String, NetworkClientConfig> entry : networks.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(slug)) {
                return Optional.ofNullable(entry.getValue());
            }
        }
        return Optional.empty();
    }

    public enum Setting {
        ENABLED("enabled=true"),
        CLIENT_ID("client-id"),
        CLIENT_SECRET("client-secret");

        private final String property;

        Setting(String property) {
            this.property = property;
        }

        String property() {
            return property;
        }

        /** The environment variable that sets this for a network. */
        public String variable(Network network) {
            return "AHEM_NETWORKS_" + network.name() + "_" + name();
        }
    }

    /**
     * @param instanceApp whether these are the credentials of the app of the instance
     * @param configurationId the login configuration of the app, for a network that has them, or null
     */
    public record ResolvedClientCredentials(String clientId, Secret clientSecret, boolean instanceApp,
            String configurationId) {

        public ResolvedClientCredentials(String clientId, Secret clientSecret, boolean instanceApp) {
            this(clientId, clientSecret, instanceApp, null);
        }

        @Override
        public String toString() {
            return "ResolvedClientCredentials[clientId=" + clientId + ", instanceApp=" + instanceApp + "]";
        }
    }
}
