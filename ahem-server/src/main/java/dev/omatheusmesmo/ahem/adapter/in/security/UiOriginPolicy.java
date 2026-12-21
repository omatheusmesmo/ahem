package dev.omatheusmesmo.ahem.adapter.in.security;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Decides whether a state-changing request under {@code /ui/} came from this instance. The sign-in and TOTP forms
 * have no CSRF token, because there is no session yet, so the browser's own metadata is the check. A request
 * without either header is allowed, so that older clients and the CLI keep working.
 */
final class UiOriginPolicy {

    private static final Set<String> STATE_CHANGING = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final String CROSS_SITE = "cross-site";
    private static final Map<String, Integer> DEFAULT_PORTS = Map.of("http", 80, "https", 443);

    private UiOriginPolicy() {
    }

    record Origin(String scheme, String host, int port) {
    }

    static boolean allowed(String method, String path, String secFetchSite, String origin, List<Origin> ownOrigins) {
        if (!STATE_CHANGING.contains(method) || !isUiPath(path)) {
            return true;
        }
        if (secFetchSite != null && CROSS_SITE.equalsIgnoreCase(secFetchSite.strip())) {
            return false;
        }
        if (origin == null) {
            return true;
        }
        return parse(origin).filter(ownOrigins::contains).isPresent();
    }

    static Optional<Origin> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            URI uri = URI.create(value.strip());
            return Optional.ofNullable(uri.getScheme())
                    .filter(scheme -> DEFAULT_PORTS.containsKey(scheme.toLowerCase(Locale.ROOT)))
                    .filter(scheme -> uri.getHost() != null)
                    .map(scheme -> of(scheme, uri.getHost(), uri.getPort()));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    static Origin of(String scheme, String host, int port) {
        String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
        int effectivePort = port == -1 ? DEFAULT_PORTS.get(normalizedScheme) : port;
        return new Origin(normalizedScheme, host.toLowerCase(Locale.ROOT), effectivePort);
    }

    private static boolean isUiPath(String path) {
        return path != null && (path.equals("/ui") || path.startsWith("/ui/"));
    }
}
