package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.util.Locale;

import dev.omatheusmesmo.ahem.cli.CliException;

/**
 * The yes or no question of the commands that approve or move publications.
 */
final class Confirmation {

    private Confirmation() {
    }

    static boolean terminal(Console console) {
        return console != null && console.isTerminal();
    }

    static void requireTerminalOrYes(Console console, boolean yes, String action) throws CliException {
        if (!yes && !terminal(console)) {
            throw CliException.usage("Refusing to " + action + " without a TTY; pass --yes to confirm");
        }
    }

    static boolean ask(Console console, String question) {
        return accepted(console.readLine("%s [y/N]: ", question));
    }

    static boolean accepted(String answer) {
        if (answer == null) {
            return false;
        }
        String normalized = answer.strip().toLowerCase(Locale.ROOT);
        return "y".equals(normalized) || "yes".equals(normalized);
    }
}
