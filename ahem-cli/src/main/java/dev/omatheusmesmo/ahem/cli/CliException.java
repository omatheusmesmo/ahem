package dev.omatheusmesmo.ahem.cli;

public class CliException extends Exception {

    public static final int FAILURE = 1;
    public static final int USAGE = 2;
    public static final int AUTHENTICATION = 3;
    public static final int UNREACHABLE = 4;

    private final int exitCode;
    private final int status;
    private final String title;
    private final String detail;

    public CliException(int exitCode, int status, String title, String detail) {
        super(title);
        this.exitCode = exitCode;
        this.status = status;
        this.title = title;
        this.detail = detail;
    }

    public static CliException usage(String detail) {
        return new CliException(USAGE, 0, "Usage error", detail);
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
}
