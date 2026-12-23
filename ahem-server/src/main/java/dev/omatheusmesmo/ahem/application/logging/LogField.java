package dev.omatheusmesmo.ahem.application.logging;

/**
 * Names of the context fields of a log event. In JSON output they are the keys of the {@code mdc} object. They are a
 * contract with whoever searches the logs, listed in docs/content/docs/self-hosting/logging.md: add names, do not
 * rename them.
 */
public final class LogField {

    public static final String EVENT = "event";
    public static final String REQUEST_ID = "requestId";
    public static final String USER_ID = "userId";
    public static final String CREDENTIAL = "credential";
    public static final String CLIENT_ADDRESS = "clientAddress";
    public static final String METHOD = "method";
    public static final String PATH = "path";
    public static final String STATUS = "status";
    public static final String DURATION_MS = "durationMs";
    public static final String ABORTED = "aborted";
    public static final String REASON = "reason";
    public static final String VIOLATIONS = "violations";
    public static final String PROBLEM_TYPE = "problemType";

    private LogField() {
    }
}
