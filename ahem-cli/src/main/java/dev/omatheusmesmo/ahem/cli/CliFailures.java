package dev.omatheusmesmo.ahem.cli;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import dev.omatheusmesmo.ahem.client.Secret;

/**
 * Reports a failure that no command expected, so that it never reaches the terminal as a bare stack
 * trace. The trace is printed only on demand, with credentials masked.
 */
public final class CliFailures {

    private static final Pattern CREDENTIAL = Pattern.compile("(?:Bearer |ahm_|aht_)[A-Za-z0-9._~+/=-]++");

    private CliFailures() {
    }

    /**
     * Prints the error document and, with {@code verbose}, the stack trace.
     *
     * @param redact masks the credentials this invocation knows about
     * @return the exit code
     */
    public static int report(CliOutput output, Throwable failure, boolean verbose, UnaryOperator<String> redact) {
        UnaryOperator<String> mask = text -> CREDENTIAL.matcher(redact.apply(text)).replaceAll(Secret.MASK);
        output.error(new CliException(CliException.FAILURE, 0, "Unexpected CLI error", mask.apply(describe(failure))));
        if (verbose) {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace, true));
            System.err.println(mask.apply(trace.toString()));
        }
        return CliException.FAILURE;
    }

    private static String describe(Throwable failure) {
        String type = failure.getClass().getName();
        return failure.getMessage() == null ? type : type + ": " + failure.getMessage();
    }
}
