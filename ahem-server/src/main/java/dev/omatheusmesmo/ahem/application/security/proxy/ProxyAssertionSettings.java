package dev.omatheusmesmo.ahem.application.security.proxy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The validated configuration. An error names the key and never repeats its value.
 */
public record ProxyAssertionSettings(
        boolean enabled,
        String issuer,
        Set<String> audiences,
        URI jwksUri,
        ProtectedPaths paths,
        Optional<String> adminEmail,
        Duration clockSkew,
        Duration fetchTimeout,
        Duration minRefreshInterval,
        Duration keysMaxAge,
        Duration keysHardMaxAge) {

    static final String PREFIX = "ahem.security.proxy-assertion.";
    static final String CERTS_PATH = "/cdn-cgi/access/certs";

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");
    private static final List<String> SIGN_IN_PATHS = List.of("/ui/j_security_check", "/ui/login/totp");
    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);
    private static final Duration MAX_FETCH_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration MAX_KEYS_AGE = Duration.ofDays(7);

    static ProxyAssertionSettings from(ProxyAssertionConfig config) {
        if (!config.enabled()) {
            return new ProxyAssertionSettings(false, "", Set.of(), null, new ProtectedPaths(List.of()),
                    Optional.empty(), Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO);
        }
        String issuer = issuer(config);
        URI jwksUri = config.jwksUri().orElseGet(() -> URI.create(issuer + CERTS_PATH));
        requireSecure(jwksUri, "jwks-uri");
        ProtectedPaths paths = paths(config.paths());
        Optional<String> adminEmail = config.adminEmail().map(String::strip).filter(email -> !email.isEmpty());
        if (adminEmail.isPresent()) {
            requireAdminEmail(adminEmail.get(), paths);
        }
        Duration keysMaxAge = between(config.keysMaxAge(), Duration.ofMinutes(1), MAX_KEYS_AGE, "keys-max-age");
        return new ProxyAssertionSettings(true, issuer, audiences(config), jwksUri, paths, adminEmail,
                between(config.clockSkew(), Duration.ZERO, MAX_CLOCK_SKEW, "clock-skew"),
                between(config.fetchTimeout(), Duration.ofMillis(100), MAX_FETCH_TIMEOUT, "fetch-timeout"),
                between(config.minRefreshInterval(), Duration.ofSeconds(1), Duration.ofHours(1),
                        "min-refresh-interval"),
                keysMaxAge,
                between(config.keysHardMaxAge(), keysMaxAge, MAX_KEYS_AGE, "keys-hard-max-age"));
    }

    private static String issuer(ProxyAssertionConfig config) {
        String issuer = config.issuer().map(String::strip).filter(value -> !value.isEmpty())
                .orElseThrow(() -> missing("issuer", "AHEM_SECURITY_PROXY_ASSERTION_ISSUER"));
        while (issuer.endsWith("/")) {
            issuer = issuer.substring(0, issuer.length() - 1);
        }
        try {
            requireSecure(URI.create(issuer), "issuer");
        } catch (IllegalArgumentException malformed) {
            throw invalid("issuer", "is not a valid URL");
        }
        return issuer;
    }

    private static Set<String> audiences(ProxyAssertionConfig config) {
        Set<String> audiences = config.audiences().orElse(List.of()).stream()
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        if (audiences.isEmpty()) {
            throw missing("audiences", "AHEM_SECURITY_PROXY_ASSERTION_AUDIENCES");
        }
        return audiences;
    }

    private static ProtectedPaths paths(List<String> configured) {
        List<String> patterns = configured.stream().map(String::strip).filter(value -> !value.isEmpty()).toList();
        if (patterns.isEmpty() || !patterns.stream().allMatch(pattern -> pattern.startsWith("/"))) {
            throw invalid("paths", "must be a list of paths that start with /");
        }
        return new ProtectedPaths(patterns);
    }

    private static void requireAdminEmail(String email, ProtectedPaths paths) {
        if (email.indexOf('@') < 1) {
            throw invalid("admin-email", "is not an e-mail address");
        }
        if (!SIGN_IN_PATHS.stream().allMatch(paths::matches)) {
            throw invalid("paths", "must cover /ui/* when " + PREFIX + "admin-email is set, because the address is"
                    + " compared at sign-in");
        }
    }

    private static void requireSecure(URI uri, String key) {
        boolean https = "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        boolean loopback = "http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && LOOPBACK_HOSTS.contains(uri.getHost());
        if (!https && !loopback) {
            throw invalid(key, "must be an https URL (http is accepted only for a loopback host)");
        }
    }

    private static Duration between(Duration value, Duration min, Duration max, String key) {
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            throw invalid(key, "must be between " + min + " and " + max);
        }
        return value;
    }

    private static IllegalStateException missing(String key, String variable) {
        return invalid(key, "is required when " + PREFIX + "enabled is true. Set " + variable);
    }

    private static IllegalStateException invalid(String key, String problem) {
        return new IllegalStateException(PREFIX + key + " " + problem + ".");
    }
}
