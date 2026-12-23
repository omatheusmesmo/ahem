package dev.omatheusmesmo.ahem.application.security.oauth;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Validates redirect URIs for OAuth 2.1 public clients. Allows HTTPS or RFC 8252 loopback HTTP URIs
 * ({@code 127.0.0.1}, {@code [::1]} and the exact name {@code localhost}, which RFC 8252 section 8.3 advises
 * against but common clients register) with dynamic ephemeral port matching. The hosts are not
 * interchangeable: a registered URI matches only a request for the same host.
 */
public final class RedirectUriValidator {

    private static final String LOOPBACK_IPV4 = "127.0.0.1";
    private static final String LOOPBACK_IPV6_BRACKETED = "[::1]";
    private static final String LOOPBACK_IPV6 = "::1";
    private static final String LOOPBACK_NAME = "localhost";

    private RedirectUriValidator() {
    }

    public static boolean isAllowedForRegistration(String raw) {
        URI uri = parseSafe(raw);
        if (uri == null || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
            return false;
        }
        String scheme = lower(uri.getScheme());
        String host = normalizeHost(uri.getHost());
        if (scheme == null || host == null || host.isBlank()) {
            return false;
        }
        if ("https".equals(scheme)) {
            return true;
        }
        return "http".equals(scheme) && isLoopbackHost(host);
    }

    public static boolean matchesRegistered(List<String> registeredUris, String requestedUri) {
        if (!isAllowedForRegistration(requestedUri) || registeredUris == null || registeredUris.isEmpty()) {
            return false;
        }
        URI requested = parseSafe(requestedUri);
        if (requested == null) {
            return false;
        }
        String requestedScheme = lower(requested.getScheme());
        String requestedHost = normalizeHost(requested.getHost());
        boolean requestedLoopback = "http".equals(requestedScheme) && isLoopbackHost(requestedHost);
        for (String registeredRaw : registeredUris) {
            if (isExactMatch(registeredRaw, requestedUri)) {
                return true;
            }
            if (requestedLoopback) {
                URI registered = parseSafe(registeredRaw);
                if (registered != null && matchesLoopbackIgnoringPort(registered, requested)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isExactMatch(String expected, String actual) {
        return expected != null && expected.equals(actual);
    }

    public static boolean isLoopbackHost(String normalizedHost) {
        return LOOPBACK_IPV4.equals(normalizedHost) || LOOPBACK_IPV6_BRACKETED.equals(normalizedHost)
                || LOOPBACK_NAME.equals(normalizedHost);
    }

    public static String hostOf(String raw) {
        URI uri = parseSafe(raw);
        return uri == null ? null : normalizeHost(uri.getHost());
    }

    private static boolean matchesLoopbackIgnoringPort(URI registered, URI requested) {
        String regScheme = lower(registered.getScheme());
        String reqScheme = lower(requested.getScheme());
        String regHost = normalizeHost(registered.getHost());
        String reqHost = normalizeHost(requested.getHost());
        if (!"http".equals(regScheme) || !"http".equals(reqScheme)) {
            return false;
        }
        if (!isLoopbackHost(regHost) || !Objects.equals(regHost, reqHost)) {
            return false;
        }
        if (requested.getPort() == 0 || registered.getPort() == 0) {
            return false;
        }
        return Objects.equals(emptyToSlash(registered.getRawPath()), emptyToSlash(requested.getRawPath()))
                && Objects.equals(registered.getRawQuery(), requested.getRawQuery());
    }

    private static URI parseSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(raw);
            if (!uri.isAbsolute()) {
                return null;
            }
            return uri;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String lowered = host.toLowerCase(Locale.ROOT);
        if (LOOPBACK_IPV6.equals(lowered)) {
            return LOOPBACK_IPV6_BRACKETED;
        }
        return lowered;
    }

    private static String emptyToSlash(String path) {
        return path == null || path.isEmpty() ? "/" : path;
    }

    private static String lower(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }
}
