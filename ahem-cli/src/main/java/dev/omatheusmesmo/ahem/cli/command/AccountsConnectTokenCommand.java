package dev.omatheusmesmo.ahem.cli.command;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.api.PastedTokenRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "connect-token", description = "Connect an account with a token generated at the network, read from --token-file or standard input")
public class AccountsConnectTokenCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Network slug, for example instagram", completer = NetworkCompleter.class)
    String network;

    @Option(name = "token-file", description = "File that holds the token; left out, it is read from standard input")
    String tokenFile;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (network == null || network.isBlank()) {
            throw CliException.usage("Pass a network to connect");
        }
        PastedTokenRequest request = new PastedTokenRequest(readToken());
        AccountResponse connected = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, authorization) -> api.connectWithToken(authorization, code, network, request)));
        Map<String, Object> result = new LinkedHashMap<>(AccountsCommand.fields(connected));
        result.put("connected", true);
        session.output().print(result);
    }

    private String readToken() throws CliException {
        String token = tokenFile == null ? fromStandardInput() : fromFile();
        if (token == null || token.isBlank()) {
            throw CliException.usage("No token was given: use --token-file or standard input");
        }
        return token.strip();
    }

    private String fromFile() throws CliException {
        try {
            return Files.readString(Path.of(tokenFile));
        } catch (IOException e) {
            throw CliException.usage("Cannot read the token file " + tokenFile);
        }
    }

    private static String fromStandardInput() throws CliException {
        Console console = System.console();
        if (console != null && console.isTerminal()) {
            char[] typed = console.readPassword("Token: ");
            return typed == null ? null : new String(typed);
        }
        try {
            return new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        } catch (IOException e) {
            throw CliException.usage("Cannot read the token from standard input");
        }
    }
}
