package dev.omatheusmesmo.ahem.client;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;

/**
 * An answer that did not come from the Ahem API: a redirect, an HTML page where data was expected, or
 * a 401 or 403 that is not the server's problem document. Only the status and the headers are looked
 * at, so a body is never read or printed.
 */
public record ProxyRefusal(int status, boolean retryable, String message) {

    public static final String TITLE = "A proxy answered instead of Ahem";

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String JSON = "application/json";
    private static final String GUIDE = "Ahem's API never does that, so a proxy in front of it wants its own "
            + "credential: configure the proxy token command or the proxy headers, or renew them (see \"CLI and "
            + "MCP clients behind a proxy\" in the self-hosting page \"Public access\")";

    /**
     * @param plainJsonAllowed whether a 401 or 403 with plain {@code application/json} is the server's
     *        own, which is the case for the OAuth endpoints
     */
    public static Optional<ProxyRefusal> detect(int status, String contentType, String location,
            boolean plainJsonAllowed) {
        String type = contentType == null ? "" : contentType.strip().toLowerCase(Locale.ROOT);
        if (status >= 300 && status < 400 && status != 304) {
            return Optional.of(new ProxyRefusal(status, true, "The server answered with a redirect to a sign-in page"
                    + target(location) + " (HTTP " + status + "). Check the server URL, including http or https. "
                    + GUIDE));
        }
        boolean html = isHtml(type);
        if (status >= 200 && status < 300 && html) {
            return Optional.of(new ProxyRefusal(status, false,
                    "The server answered with a sign-in page (an HTML page where data was expected). " + GUIDE));
        }
        boolean fromServer = type.startsWith(PROBLEM_JSON) || plainJsonAllowed && type.startsWith(JSON);
        if ((status == 401 || status == 403) && !fromServer) {
            return Optional.of(new ProxyRefusal(status, status == 401, "The request was refused with HTTP " + status
                    + (html ? " and a sign-in page" : "") + ", not by Ahem. " + GUIDE));
        }
        return Optional.empty();
    }

    public static boolean isHtml(String contentType) {
        String type = contentType == null ? "" : contentType.strip().toLowerCase(Locale.ROOT);
        return type.startsWith("text/html") || type.startsWith("application/xhtml");
    }

    /** Only the origin: the path and query of a sign-in redirect carry tokens. */
    private static String target(String location) {
        if (location == null) {
            return "";
        }
        try {
            URI uri = new URI(location);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "";
            }
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            return " at " + uri.getScheme() + "://" + uri.getHost() + port;
        } catch (URISyntaxException invalid) {
            return "";
        }
    }
}
