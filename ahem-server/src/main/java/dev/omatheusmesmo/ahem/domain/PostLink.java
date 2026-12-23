package dev.omatheusmesmo.ahem.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * The address of a published post, as far as it may be handed out as a link: {@code https} on a host of its
 * network, with no user information and no port. Anything else a network answered is treated as no link.
 */
public final class PostLink {

    private PostLink() {
    }

    public static String safe(Network network, String url) {
        if (network == null || url == null) {
            return null;
        }
        String candidate = url.strip();
        try {
            URI uri = new URI(candidate);
            String authority = uri.getRawAuthority();
            return "https".equalsIgnoreCase(uri.getScheme()) && authority != null
                    && hosts(network).contains(authority.toLowerCase(Locale.ROOT)) ? candidate : null;
        } catch (URISyntaxException malformed) {
            return null;
        }
    }

    public static String safeOnAnyNetwork(String url) {
        return Arrays.stream(Network.values())
                .map(network -> safe(network, url))
                .filter(link -> link != null)
                .findFirst()
                .orElse(null);
    }

    private static Set<String> hosts(Network network) {
        return switch (network) {
            case X -> Set.of("x.com");
            case LINKEDIN -> Set.of("www.linkedin.com");
            case INSTAGRAM -> Set.of("www.instagram.com", "instagram.com");
            case YOUTUBE -> Set.of("www.youtube.com", "youtube.com", "youtu.be");
        };
    }
}
