package dev.omatheusmesmo.ahem.application.oauth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig.NetworkClientConfig;
import dev.omatheusmesmo.ahem.domain.Network;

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
        String base = config.publicBaseUrl().strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/oauth/callback/" + slug(network);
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

    public static ResolvedClientCredentials requireConfigured(OAuthConfig config, Network network) {
        String slug = slug(network);
        NetworkClientConfig client = findConfig(config, network).orElse(null);
        List<String> missing = new ArrayList<>();
        if (client == null || !client.enabled()) {
            missing.add("ahem.networks." + slug + ".enabled=true");
        }
        String clientId = client == null ? null : client.clientId().map(String::strip).filter(v -> !v.isEmpty()).orElse(null);
        if (clientId == null) {
            missing.add("ahem.networks." + slug + ".client-id");
        }
        String clientSecret = client == null ? null
                : client.clientSecret().map(String::strip).filter(v -> !v.isEmpty()).orElse(null);
        if (clientSecret == null) {
            missing.add("ahem.networks." + slug + ".client-secret");
        }
        if (!missing.isEmpty()) {
            throw new NetworkNotConfiguredException(network,
                    "Network " + slug + " is not configured; set: " + String.join(", ", missing));
        }
        return new ResolvedClientCredentials(clientId, clientSecret, true);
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

    /**
     * @param instanceApp whether these are the credentials of the app of the instance
     */
    public record ResolvedClientCredentials(String clientId, String clientSecret, boolean instanceApp) {

        @Override
        public String toString() {
            return "ResolvedClientCredentials[clientId=" + clientId + ", instanceApp=" + instanceApp + "]";
        }
    }
}
