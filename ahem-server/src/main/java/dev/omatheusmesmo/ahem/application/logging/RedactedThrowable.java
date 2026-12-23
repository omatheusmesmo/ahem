package dev.omatheusmesmo.ahem.application.logging;

/**
 * Stands in for an exception whose message, or the message of one of its causes, holds a credential. It keeps the
 * type name, the stack trace and the causes.
 */
final class RedactedThrowable extends Throwable {

    private static final long serialVersionUID = 1L;
    private static final int MAX_DEPTH = 20;

    private RedactedThrowable(String description, Throwable cause, StackTraceElement[] stackTrace) {
        super(description, cause);
        setStackTrace(stackTrace);
    }

    static boolean isNeededFor(Throwable thrown) {
        return isNeededFor(thrown, 0);
    }

    static Throwable copyOf(Throwable thrown) {
        return copyOf(thrown, 0);
    }

    @Override
    public String toString() {
        return getMessage();
    }

    private static boolean isNeededFor(Throwable thrown, int depth) {
        if (thrown == null || depth == MAX_DEPTH) {
            return false;
        }
        String description = thrown.toString();
        if (description != null && !LogText.redact(description).equals(description)) {
            return true;
        }
        for (Throwable suppressed : thrown.getSuppressed()) {
            if (isNeededFor(suppressed, depth + 1)) {
                return true;
            }
        }
        return isNeededFor(thrown.getCause(), depth + 1);
    }

    private static Throwable copyOf(Throwable thrown, int depth) {
        if (thrown == null || depth == MAX_DEPTH) {
            return null;
        }
        RedactedThrowable copy = new RedactedThrowable(LogText.redact(String.valueOf(thrown)),
                copyOf(thrown.getCause(), depth + 1), thrown.getStackTrace());
        for (Throwable suppressed : thrown.getSuppressed()) {
            Throwable safe = copyOf(suppressed, depth + 1);
            if (safe != null) {
                copy.addSuppressed(safe);
            }
        }
        return copy;
    }
}
