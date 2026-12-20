package dev.omatheusmesmo.ahem.cli.command;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.AccountConnectResponse;
import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "connect", description = "Open the authorization URL and wait for the new account")
public class AccountsConnectCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Network slug, for example linkedin", completer = NetworkCompleter.class)
    String network;

    @Option(name = "timeout", description = "Seconds to wait for authorization", defaultValue = "60")
    int timeout;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (network == null || network.isBlank()) {
            throw CliException.usage("Pass a network to connect");
        }
        if (timeout < 1) {
            throw CliException.usage("--timeout must be at least 1 second");
        }
        Set<UUID> known = accounts(session).stream().map(AccountResponse::id).collect(Collectors.toSet());
        AccountConnectResponse authorization = session.api().call(session.settings(),
                (api, authorizationHeader) -> api.connect(authorizationHeader, network));
        String url = authorization.authorizationUrl().toString();
        Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("authorizationUrl", url);
        pending.put("expiresAt", authorization.expiresAt() == null ? null : authorization.expiresAt().toString());
        System.err.println("Open this URL to authorize: " + url);

        openBrowser(url);
        AccountResponse connected = waitForNewAccount(session, known, timeout);
        if (connected == null) {
            Map<String, Object> result = new LinkedHashMap<>(pending);
            result.put("connected", false);
            session.output().print(result);
            return;
        }
        Map<String, Object> result = new LinkedHashMap<>(AccountsCommand.fields(connected));
        result.put("connected", true);
        session.output().print(result);
    }

    private static List<AccountResponse> accounts(Session session) throws CliException {
        return session.api().call(session.settings(), (api, authorization) -> api.accounts(authorization, 0, 100));
    }

    private static AccountResponse waitForNewAccount(Session session, Set<UUID> known, int timeout)
            throws CliException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeout);
        while (System.nanoTime() < deadline) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw CliException.usage("Interrupted while waiting for the account");
            }
            for (AccountResponse account : accounts(session)) {
                if (!known.contains(account.id())) {
                    return account;
                }
            }
        }
        return null;
    }

    private static void openBrowser(String url) {
        if (!open(new ProcessBuilder("xdg-open", url))) {
            open(new ProcessBuilder("open", url));
        }
    }

    private static boolean open(ProcessBuilder builder) {
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        try {
            Process process = builder.start();
            if (!process.waitFor(Duration.ofSeconds(1))) {
                process.destroy();
                return false;
            }
            return process.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }
}
