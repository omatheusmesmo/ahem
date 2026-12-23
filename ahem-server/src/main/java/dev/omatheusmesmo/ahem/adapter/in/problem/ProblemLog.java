package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.util.UUID;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;

/**
 * Writes the one log line that says why a request failed. The {@code errorId} the client received is the id of the
 * request, so it also finds every other line of that request.
 * <p>
 * The line holds no request header, query or body, and the token in a public media path is masked. A server error is
 * logged with its stack trace, which is the only place its cause can be read.
 */
public final class ProblemLog {

    static final String CATEGORY = "dev.omatheusmesmo.ahem.problem";
    static final String EVENT = "request.problem";
    static final String MESSAGE = "request problem";

    private static final Logger LOG = Logger.getLogger(CATEGORY);
    private static final int MAX_PATH = 200;
    private static final int MAX_REASON = 300;
    private static final int INTERNAL_ERROR = 500;

    private ProblemLog() {
    }

    /**
     * Logs the failure and returns its {@code errorId}: the id of the current request, or a new one where there is no
     * request.
     */
    static String write(int status, String type, String path, String reason, String violations, Throwable cause) {
        String errorId = LogFields.currentValue(LogField.REQUEST_ID).orElseGet(() -> UUID.randomUUID().toString());
        LogFields.event(EVENT)
                .and(LogField.REQUEST_ID, errorId)
                .and(LogField.STATUS, status)
                .and(LogField.PROBLEM_TYPE, type)
                .and(LogField.PATH, truncate(absolute(path), MAX_PATH))
                .and(LogField.REASON, truncate(reason, MAX_REASON))
                .and(LogField.VIOLATIONS, truncate(violations, MAX_REASON))
                .log(LOG, levelOf(status), MESSAGE, status >= INTERNAL_ERROR ? cause : null);
        return errorId;
    }

    private static Level levelOf(int status) {
        if (status == INTERNAL_ERROR) {
            return Level.ERROR;
        }
        return status > INTERNAL_ERROR ? Level.WARN : Level.INFO;
    }

    /**
     * The mask of public media tokens needs the leading slash, which some callers leave out.
     */
    private static String absolute(String path) {
        return path == null || path.startsWith("/") ? path : "/" + path;
    }

    private static String truncate(String value, int maxLength) {
        return value == null ? null : LogText.truncate(value, maxLength);
    }
}
