package dev.omatheusmesmo.ahem.cli.command;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.ApiKeyResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "list", description = "List API keys")
public class KeysListCommand extends AhemCommand {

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
        List<ApiKeyResponse> keys = session.api().call(session.settings(),
                (api, authorization) -> api.keys(authorization, page, size));
        session.output().printList(keys.stream().map(KeysListCommand::fields).toList());
    }

    static String roleNames(Set<String> roles) {
        return roles.stream().sorted(Comparator.naturalOrder()).collect(Collectors.joining(","));
    }

    private static Map<String, Object> fields(ApiKeyResponse key) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", key.id().toString());
        fields.put("name", key.name());
        fields.put("prefix", key.prefix());
        fields.put("roles", roleNames(key.roles()));
        fields.put("createdAt", instant(key.createdAt()));
        fields.put("lastUsedAt", instant(key.lastUsedAt()));
        fields.put("revokedAt", instant(key.revokedAt()));
        return fields;
    }

    private static String instant(Instant value) {
        return value == null ? null : value.toString();
    }
}
