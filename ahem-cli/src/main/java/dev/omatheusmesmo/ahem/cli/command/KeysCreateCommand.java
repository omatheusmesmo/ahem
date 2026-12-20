package dev.omatheusmesmo.ahem.cli.command;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApiKeyCreatedResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "create", description = "Create an API key")
public class KeysCreateCommand extends AhemCommand {

    private static final Set<String> ROLES = Set.of("reader", "editor", "approver", "admin");

    @Mixin
    GlobalOptions options;

    @Option(name = "name", description = "Label that identifies the key", required = true)
    String name;

    @Option(name = "roles", description = "Comma separated roles: reader, editor, approver, admin", required = true)
    String roles;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Set<String> granted = parseRoles(roles);
        ApiKeyCreatedResponse created = session.api().call(session.settings(),
                (api, authorization) -> api.createKey(authorization, new ApiKeyCreateRequest(name, granted)));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", created.id().toString());
        fields.put("name", created.name());
        fields.put("prefix", created.prefix());
        fields.put("roles", KeysListCommand.roleNames(created.roles()));
        fields.put("createdAt", created.createdAt() == null ? null : created.createdAt().toString());
        fields.put("key", created.key());
        session.output().print(fields);
    }

    private static Set<String> parseRoles(String value) throws CliException {
        List<String> parts = Arrays.stream(value == null ? new String[0] : value.split(","))
                .map(String::strip)
                .toList();
        if (parts.isEmpty() || parts.stream().anyMatch(part -> part.isEmpty() || !ROLES.contains(part))) {
            throw CliException.usage("--roles must list reader, editor, approver or admin");
        }
        return Set.copyOf(parts);
    }
}
