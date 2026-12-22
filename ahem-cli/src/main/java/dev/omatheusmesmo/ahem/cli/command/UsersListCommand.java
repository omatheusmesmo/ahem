package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "list", generateHelp = true, description = "List the users of the instance")
public class UsersListCommand extends AhemCommand {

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
        List<UserResponse> users = session.api().call(session.settings(),
                (api, authorization) -> api.users(authorization, page, size));
        session.output().printList(users.stream().map(UsersListCommand::fields).toList());
    }

    static Map<String, Object> fields(UserResponse user) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", user.id().toString());
        fields.put("username", user.username());
        fields.put("displayName", user.displayName());
        fields.put("email", user.email());
        fields.put("instanceRole", user.instanceRole());
        fields.put("roleCeiling", user.roleCeiling());
        fields.put("status", user.status());
        fields.put("createdAt", user.createdAt() == null ? null : user.createdAt().toString());
        fields.put("disabledAt", user.disabledAt() == null ? null : user.disabledAt().toString());
        return fields;
    }
}
