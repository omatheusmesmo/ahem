package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * The only way to turn a request value into a redirect target in the web UI.
 *
 * <p>
 * A target is accepted when it starts with {@code /ui/} or with {@code /oauth/authorize?}, when it is printable
 * ASCII without spaces, when it has no backslash and no percent-encoded control character ({@code %00} to
 * {@code %1f}, {@code %7f}, in any case), and when it parses as a URI with no scheme and no authority. The rules
 * differ for the two parts of the target, because only the path can point the browser at another host: the path
 * (everything before the first {@code ?} or {@code #}) has no double slash, no encoded slash or backslash
 * ({@code %2f}, {@code %5c}), no {@code ..} segment after percent-decoding and no encoded control character. The
 * query and the fragment are data, so a double slash, a colon, brackets and an unencoded {@code http://} URL are
 * allowed there, because clients send consent returns such as {@code redirect_uri=http://127.0.0.1:53682/callback}
 * without encoding them. Anything else falls back to {@link #DEFAULT_TARGET}. The query and the fragment are kept
 * exactly as they were received.
 */
final class UiRedirectTargets {

    static final String DEFAULT_TARGET = "/ui/dashboard";

    private static final String UI_PREFIX = "/ui/";
    private static final String CONSENT_PREFIX = "/oauth/authorize?";
    private static final int MAX_DESCRIBED_LENGTH = 120;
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
        if (!isPrintableAscii(candidate) || candidate.contains("\\") || ENCODED_CONTROL.matcher(candidate).find()) {
            return false;
        }
        String path = pathPart(candidate);
        if (path.contains("//") || ENCODED_SLASH_OR_BACKSLASH.matcher(path).find() || hasDotDotSegment(path)) {
            return false;
        }
        return isSchemeless(candidate);
    }

    /**
     * Describes a refused target for a log line: the path part only, without control characters and capped in
     * length. The query and the fragment are never logged, because they can carry an OAuth code or state.
     */
    static String describeRefused(String candidate) {
        if (candidate == null) {
            return "";
        }
        StringBuilder described = new StringBuilder();
        for (char character : pathPart(candidate).toCharArray()) {
            if (character >= 0x20 && character != 0x7F && described.length() < MAX_DESCRIBED_LENGTH) {
                described.append(character);
            }
        }
        return described.toString();
    }

    private static String pathPart(String candidate) {
        return candidate.split("[?#]", 2)[0];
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
