package dev.omatheusmesmo.ahem.application.media;

import java.net.URI;
import java.util.List;
import java.util.Optional;

/**
 * Instagram (and any later network that fetches media) needs the public media address
 * ({@link PublicMediaAddress}) to be an https origin. An http one is reported, not treated as a failed
 * boot: local sign-in still works, and publishing to that network will not.
 */
public final class PublicMediaReadiness {

    private PublicMediaReadiness() {
    }

    public static boolean https(String publicBaseUrl) {
        if (publicBaseUrl == null || publicBaseUrl.isBlank()) {
            return false;
        }
        try {
            String scheme = URI.create(publicBaseUrl.strip()).getScheme();
            return "https".equalsIgnoreCase(scheme);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public static Optional<String> warning(List<String> enabledGatewayNetworks, String publicBaseUrl) {
        if (enabledGatewayNetworks == null || enabledGatewayNetworks.isEmpty() || https(publicBaseUrl)) {
            return Optional.empty();
        }
        return Optional.of("Public media gateway: " + String.join(", ", enabledGatewayNetworks)
                + " is enabled but the public media address (ahem.public-media.base-url, or ahem.public-base-url when"
                + " that is unset) is not an https URL (" + displayable(publicBaseUrl)
                + "). Networks that fetch media need an https origin they can reach.");
    }

    private static String displayable(String publicBaseUrl) {
        if (publicBaseUrl == null || publicBaseUrl.isBlank()) {
            return "unset";
        }
        String stripped = publicBaseUrl.strip();
        return stripped.length() > 200 ? stripped.substring(0, 200) : stripped;
    }
}
