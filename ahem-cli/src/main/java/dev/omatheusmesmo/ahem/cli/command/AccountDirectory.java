package dev.omatheusmesmo.ahem.cli.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.cli.ApiGateway;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Settings;

/** The connected accounts, to turn {@code <network>[:<account>]} into an account and back. */
record AccountDirectory(List<AccountResponse> accounts) {

    private static final int PAGE_SIZE = 100;

    static AccountDirectory load(ApiGateway gateway, Settings settings) throws CliException {
        List<AccountResponse> all = new ArrayList<>();
        int page = 0;
        List<AccountResponse> found;
        do {
            int current = page++;
            found = gateway.call(settings, (api, auth) -> api.accounts(auth, current, PAGE_SIZE));
            all.addAll(found);
        } while (!found.isEmpty());
        return new AccountDirectory(all);
    }

    AccountResponse resolve(String target) throws CliException {
        int colon = target.indexOf(':');
        String network = (colon < 0 ? target : target.substring(0, colon)).strip();
        String wanted = colon < 0 ? null : handle(target.substring(colon + 1));
        List<AccountResponse> onNetwork = accounts.stream()
                .filter(account -> account.network().equalsIgnoreCase(network))
                .toList();
        if (onNetwork.isEmpty()) {
            throw CliException.usage("No connected account for --to " + target);
        }
        List<AccountResponse> matches = wanted == null ? onNetwork
                : onNetwork.stream()
                        .filter(account -> wanted.equals(handle(account.handle()))
                                || wanted.equals(account.id().toString()))
                        .toList();
        if (matches.size() == 1) {
            return matches.getFirst();
        }
        String names = onNetwork.stream()
                .map(account -> network.toLowerCase(Locale.ROOT) + ":" + account.handle())
                .collect(Collectors.joining(", "));
        throw CliException.usage((matches.isEmpty() ? "No account matches --to " + target
                : "Several accounts match --to " + target) + ". Name one of: " + names);
    }

    String describe(UUID accountId) {
        if (accountId == null) {
            return "-";
        }
        return accounts.stream()
                .filter(account -> account.id().equals(accountId))
                .map(account -> account.network().toLowerCase(Locale.ROOT) + ":" + account.handle())
                .findFirst()
                .orElseGet(accountId::toString);
    }

    private static String handle(String value) {
        String stripped = value.strip();
        return (stripped.startsWith("@") ? stripped.substring(1) : stripped).toLowerCase(Locale.ROOT);
    }
}
