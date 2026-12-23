package dev.omatheusmesmo.ahem.cli.command;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "health", description = "Show credential expiry and health of connected accounts")
public class AccountsHealthCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "page", description = "Page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<AccountHealthResponse> health = session.api().call(session.settings(),
                (api, authorization) -> api.accountHealth(authorization, page, size));
        session.output().printList(health.stream().map(AccountsHealthCommand::fields).toList());
    }

    private static Map<String, Object> fields(AccountHealthResponse entry) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("accountId", entry.accountId().toString());
        fields.put("network", entry.network());
        fields.put("handle", entry.handle());
        fields.put("status", entry.status());
        fields.put("healthStatus", entry.healthStatus());
        fields.put("accessTokenExpiresAt", instant(entry.accessTokenExpiresAt()));
        fields.put("refreshTokenExpiresAt", instant(entry.refreshTokenExpiresAt()));
        fields.put("reauthRequiredBy", instant(entry.reauthRequiredBy()));
        fields.put("publishingQuotaUsed", entry.publishingQuotaUsed());
        fields.put("publishingQuotaLimit", entry.publishingQuotaLimit());
        fields.put("permissionHint", entry.permissionHint());
        return fields;
    }

    private static String instant(Instant value) {
        return value == null ? null : value.toString();
    }
}
