package dev.omatheusmesmo.ahem.cli;

public class CliException extends Exception {

    public static final int FAILURE = 1;
    public static final int USAGE_ERROR = 2;
    public static final int AUTHENTICATION = 3;
    public static final int UNREACHABLE = 4;
    public static final int BLOCKED = 5;

    private final int exitCode;
    private final int status;
    private final String title;
    private final String detail;
    private final String instance;
    private final String errorId;

    public CliException(int exitCode, int status, String title, String detail) {
        this(exitCode, status, title, detail, null);
    }

    public CliException(int exitCode, int status, String title, String detail, String instance) {
        this(exitCode, status, title, detail, instance, null);
    }

    public CliException(int exitCode, int status, String title, String detail, String instance, String errorId) {
        super(title);
        this.exitCode = exitCode;
        this.status = status;
        this.title = title;
        this.detail = detail;
        this.instance = instance;
        this.errorId = errorId;
    }

    public static CliException usage(String detail) {
        return new CliException(USAGE_ERROR, 0, "Usage error", detail);
    }

    public String instance() {
        return instance;
    }

    public String errorId() {
        return errorId;
    }

    public int exitCode() {
        return exitCode;
    }

    public int status() {
        return status;
    }

    public String title() {
        return title;
    }

    public String detail() {
        return detail;
    }

    /** How long the server, or something in front of it, asks to wait, or null when it did not say. */
    public Long retryAfterSeconds() {
        return null;
    }
}
