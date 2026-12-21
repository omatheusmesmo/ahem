package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The only way to turn a request value into a redirect target in the web UI.
 *
 * <p>
 * A target is accepted when it starts with {@code /ui/} or with the {@code /oauth/authorize?} consent return,
 * and when it is written in printable ASCII without spaces, backslashes or a double slash. A path has no
 * {@code ..} segment, also when it is percent-encoded ({@code %2e%2e}, {@code .%2e} and so on), and no encoded
 * slash or backslash ({@code %2f}, {@code %5c}). A percent-encoded control character ({@code %00} to {@code %1f},
 * {@code %7f}) is refused too. The target must parse as a URI without a scheme or an authority. A query string and
 * a fragment are kept as they are. Anything else falls back to {@link #DEFAULT_TARGET}.
 */
final class UiRedirectTargets {

    static final String DEFAULT_TARGET = "/ui/dashboard";

    private static final String UI_PREFIX = "/ui/";
    private static final String CONSENT_PREFIX = "/oauth/authorize?";
    private static final Pattern ENCODED_CONTROL = Pattern.compile("%(?:[01][0-9a-f]|7f)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENCODED_SLASH_OR_BACKSLASH = Pattern.compile("%(?:2f|5c)", Pattern.CASE_INSENSITIVE);

    private UiRedirectTargets() {
    }

    static String localTarget(String candidate) {
        return isAllowed(candidate) ? candidate : DEFAULT_TARGET;
    }

    static boolean isAllowed(String candidate) {
        if (candidate == null || !(candidate.startsWith(UI_PREFIX) || candidate.startsWith(CONSENT_PREFIX))) {
            return false;
        }
        if (!isPrintableAscii(candidate) || candidate.contains("\\") || candidate.contains("//")) {
            return false;
        }
        if (ENCODED_CONTROL.matcher(candidate).find()) {
            return false;
        }
        String path = candidate.split("[?#]", 2)[0];
        if (ENCODED_SLASH_OR_BACKSLASH.matcher(path).find() || hasDotDotSegment(path)) {
            return false;
        }
        return isSchemeless(candidate);
    }

    private static boolean isPrintableAscii(String candidate) {
        return candidate.chars().allMatch(character -> character >= 0x21 && character <= 0x7E);
    }

    private static boolean hasDotDotSegment(String path) {
        try {
            String decoded = URLDecoder.decode(path, StandardCharsets.UTF_8);
            for (String segment : decoded.split("/", -1)) {
                if ("..".equals(segment)) {
                    return true;
                }
            }
            return false;
        } catch (IllegalArgumentException malformedEscape) {
            return true;
        }
    }

    private static boolean isSchemeless(String candidate) {
        try {
            URI uri = URI.create(candidate);
            return uri.getScheme() == null && uri.getRawAuthority() == null && uri.getRawPath() != null;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }
}
