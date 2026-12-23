package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.util.UUID;

import org.jboss.logging.Logger;

/**
 * Writes the one log line of a failed request, which carries the {@code errorId} the client received.
 * <p>
 * The line holds no request header, query or body. Text that can contain user input is reduced to one
 * line of visible characters, and the token in a public media path is left out. A server error is
 * logged with its stack trace, which is the only place its cause can be read.
 */
public final class ProblemLog {

    public static final String CATEGORY = "dev.omatheusmesmo.ahem.problem";

    private static final Logger LOG = Logger.getLogger(CATEGORY);
    private static final String PUBLIC_MEDIA = "/public/media/";
    private static final int MAX_TEXT = 300;
    private static final int SERVER_ERROR = 500;

    private ProblemLog() {
    }

    public static String newErrorId() {
        return UUID.randomUUID().toString();
    }

    public static void write(String errorId, int status, String type, String path, String detail, Throwable cause) {
        String line = "errorId=" + errorId + " status=" + status + " type=" + type + " path=\"" + path(path)
                + "\" detail=\"" + singleLine(detail) + "\"";
        if (status >= SERVER_ERROR) {
            LOG.error(line, cause);
        } else {
            LOG.info(line);
        }
    }

    private static String path(String path) {
        if (path == null) {
            return "";
        }
        String absolute = path.startsWith("/") ? path : "/" + path;
        return absolute.startsWith(PUBLIC_MEDIA) ? PUBLIC_MEDIA : singleLine(absolute);
    }

    static String singleLine(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        text.codePoints().limit(MAX_TEXT).forEach(point -> clean.appendCodePoint(visible(point)));
        return clean.toString();
    }

    private static int visible(int point) {
        if (point == '"') {
            return '\'';
        }
        int category = Character.getType(point);
        boolean hidden = Character.isISOControl(point) || category == Character.LINE_SEPARATOR
                || category == Character.PARAGRAPH_SEPARATOR || category == Character.FORMAT
                || category == Character.SURROGATE;
        return hidden ? '_' : point;
    }
}
