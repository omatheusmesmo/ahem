package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.CliOutput;
import dev.omatheusmesmo.ahem.password.Argon2idPhc;
import dev.omatheusmesmo.ahem.password.PasswordPolicy;
import dev.omatheusmesmo.ahem.password.PasswordRejectedException;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Arc;

@CommandDefinition(generateHelp = true, name = "hash-password", description = "Print the Argon2id hash of a new admin password (the value for AHEM_ADMIN_PASSWORD_HASH)")
public class HashPasswordCommand implements Command<CommandInvocation> {

    private static final int STANDARD_INPUT_LIMIT = 4096;

    @Option(name = "stdin", hasValue = false, description = "Read the password from standard input (one line) instead of the terminal")
    boolean stdin;

    @Option(name = "min-length", defaultValue = "20", description = "Minimum password length, from 20 to 128")
    int minLength;

    @Option(name = "username", description = "Admin user name: the password must not be the same")
    String username;

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        try {
            System.out.println(hashNewPassword(System.in));
            return CommandResult.SUCCESS;
        } catch (CliException e) {
            new CliOutput(Arc.container().instance(JqMapper.class).get(), false, false).error(e);
            return CommandResult.valueOf(e.exitCode());
        }
    }

    String hashNewPassword(InputStream standardInput) throws CliException {
        PasswordPolicy policy = policy();
        char[] password = readPassword(standardInput);
        try {
            policy.check(password, username);
            return new Argon2idPhc(new SecureRandom()).hash(password);
        } catch (PasswordRejectedException rejected) {
            throw new CliException(CliException.USAGE_ERROR, 0, "Password rejected", rejected.getMessage());
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private PasswordPolicy policy() throws CliException {
        try {
            return new PasswordPolicy(minLength);
        } catch (IllegalArgumentException invalid) {
            throw CliException.usage("--min-length must be between " + PasswordPolicy.ABSOLUTE_MIN_LENGTH + " and "
                    + PasswordPolicy.MAX_LENGTH + "; a shorter password is never accepted");
        }
    }

    private char[] readPassword(InputStream standardInput) throws CliException {
        if (stdin) {
            return readLineFrom(standardInput);
        }
        Console console = System.console();
        if (console == null || !console.isTerminal()) {
            throw CliException.usage("There is no terminal to ask for the password: pipe it in with --stdin");
        }
        return readTwiceFromTerminal(console);
    }

    private static char[] readTwiceFromTerminal(Console console) throws CliException {
        char[] first = console.readPassword("New admin password: ");
        char[] repeat = console.readPassword("Repeat the password: ");
        try {
            if (first == null || repeat == null) {
                wipe(first);
                throw CliException.usage("No password was entered");
            }
            if (!Arrays.equals(first, repeat)) {
                wipe(first);
                throw CliException.usage("The two passwords do not match; nothing was printed");
            }
            return first;
        } finally {
            if (repeat != null) {
                Arrays.fill(repeat, '\0');
            }
        }
    }

    private static void wipe(char[] secret) {
        if (secret != null) {
            Arrays.fill(secret, '\0');
        }
    }

    private static char[] readLineFrom(InputStream standardInput) throws CliException {
        char[] buffer = new char[STANDARD_INPUT_LIMIT];
        try {
            int length = readLine(new InputStreamReader(standardInput, StandardCharsets.UTF_8), buffer);
            int end = length > 0 && buffer[length - 1] == '\r' ? length - 1 : length;
            return Arrays.copyOf(buffer, end);
        } catch (IOException unreadable) {
            throw CliException.usage("Cannot read the password from standard input");
        } finally {
            Arrays.fill(buffer, '\0');
        }
    }

    private static int readLine(Reader reader, char[] buffer) throws IOException, CliException {
        int length = 0;
        int read = reader.read();
        while (read != -1 && read != '\n') {
            if (length == buffer.length) {
                throw new CliException(CliException.USAGE_ERROR, 0, "Password rejected", "The password must have at most "
                        + PasswordPolicy.MAX_LENGTH + " characters; standard input has more than "
                        + STANDARD_INPUT_LIMIT + " before its line break.");
            }
            buffer[length++] = (char) read;
            read = reader.read();
        }
        return length;
    }
}
