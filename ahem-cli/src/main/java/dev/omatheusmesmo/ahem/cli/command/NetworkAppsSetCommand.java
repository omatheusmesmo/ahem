package dev.omatheusmesmo.ahem.cli.command;

import java.io.ByteArrayOutputStream;
import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.NetworkAppRequest;
import dev.omatheusmesmo.ahem.api.NetworkAppResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "set", generateHelp = true, description = "Store your developer app for a network; the client secret is read from a file, the terminal or standard input")
public class NetworkAppsSetCommand extends AhemCommand {

    private static final int MAX_SECRET_LENGTH = 2048;

    @Mixin
    GlobalOptions options;

    @Argument(description = "Network: x, linkedin, instagram or youtube", completer = NetworkCompleter.class)
    String network;

    @Option(name = "client-id", description = "Client id of your app", required = true)
    String clientId;

    @Option(name = "client-secret-file", description = "File that holds the client secret")
    String clientSecretFile;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (network == null || network.isBlank()) {
            throw CliException.usage("Pass the network");
        }
        String secret = readSecret(System.console(), System.in);
        NetworkAppResponse saved = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, authorization) -> api.saveNetworkApp(authorization, code, network,
                        new NetworkAppRequest(clientId, secret))));
        session.output().print(NetworkAppsListCommand.fields(saved));
    }

    String readSecret(Console console, InputStream standardInput) throws CliException {
        if (clientSecretFile != null) {
            try (InputStream file = Files.newInputStream(Path.of(clientSecretFile))) {
                return firstLine(file);
            } catch (IOException | InvalidPathException unreadable) {
                throw CliException.usage("Cannot read the client secret file " + clientSecretFile);
            }
        }
        if (console != null && console.isTerminal()) {
            char[] typed = console.readPassword("Client secret: ");
            return valid(typed == null ? "" : new String(typed));
        }
        try {
            return firstLine(standardInput);
        } catch (IOException unreadable) {
            throw CliException.usage("Cannot read the client secret from standard input");
        }
    }

    private static String firstLine(InputStream input) throws IOException, CliException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int read = input.read();
        while (read != -1 && read != '\n' && line.size() <= MAX_SECRET_LENGTH + 1) {
            line.write(read);
            read = input.read();
        }
        return valid(line.toString(StandardCharsets.UTF_8));
    }

    private static String valid(String raw) throws CliException {
        String secret = raw.strip();
        if (secret.isEmpty() || secret.length() > MAX_SECRET_LENGTH) {
            throw CliException.usage("The client secret must be one line of 1 to " + MAX_SECRET_LENGTH + " characters");
        }
        return secret;
    }
}
