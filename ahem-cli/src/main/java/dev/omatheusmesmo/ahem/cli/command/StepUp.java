package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.util.function.Supplier;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.StepUpRequiredCliException;

/**
 * Sends a request that may need a fresh authenticator code. A code typed at the prompt reaches neither the process
 * list nor a history file, so it is asked for when the server demands one and {@code --totp} was left out.
 */
final class StepUp {

    @FunctionalInterface
    interface Request<T> {

        T send(String totp) throws CliException;
    }

    private StepUp() {
    }

    static <T> T send(String option, Request<T> request) throws CliException {
        return send(option, StepUp::prompt, request);
    }

    static <T> T send(String option, Supplier<String> prompt, Request<T> request) throws CliException {
        String given = option == null || option.isBlank() ? null : option.strip();
        try {
            return request.send(given);
        } catch (StepUpRequiredCliException demanded) {
            String typed = given == null ? prompt.get() : null;
            if (typed == null || typed.isBlank()) {
                throw demanded.namingTheOption();
            }
            return request.send(typed.strip());
        }
    }

    private static String prompt() {
        Console console = System.console();
        if (console == null || !console.isTerminal()) {
            return null;
        }
        char[] typed = console.readPassword("Authenticator code: ");
        return typed == null ? null : new String(typed);
    }
}
