package dev.omatheusmesmo.ahem.application.security.proxy;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The paths that need an assertion. A pattern ending in {@code /*} covers the prefix and everything below it, any
 * other pattern covers exactly one path. Matrix parameters, repeated slashes and a trailing slash are ignored, so a
 * variant spelling of a protected path is protected too.
 */
public record ProtectedPaths(List<String> patterns) {

    private static final String WILDCARD = "/*";
    private static final Pattern MATRIX_PARAMETERS = Pattern.compile(";[^/]*");
    private static final Pattern REPEATED_SLASHES = Pattern.compile("/{2,}");

    public ProtectedPaths {
        patterns = List.copyOf(patterns);
    }

    public boolean matches(String path) {
        String canonical = canonical(path);
        return patterns.stream().anyMatch(pattern -> matches(pattern, canonical));
    }

    private static boolean matches(String pattern, String path) {
        if (!pattern.endsWith(WILDCARD)) {
            return path.equals(pattern);
        }
        String base = pattern.substring(0, pattern.length() - WILDCARD.length());
        return path.equals(base) || path.startsWith(base + "/");
    }

    private static String canonical(String path) {
        String stripped = MATRIX_PARAMETERS.matcher(path).replaceAll("");
        String collapsed = REPEATED_SLASHES.matcher(stripped).replaceAll("/");
        return collapsed.length() > 1 && collapsed.endsWith("/")
                ? collapsed.substring(0, collapsed.length() - 1)
                : collapsed;
    }
}
