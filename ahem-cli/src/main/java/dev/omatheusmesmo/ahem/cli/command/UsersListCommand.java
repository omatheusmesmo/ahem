package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;

@CommandDefinition(name = "list", generateHelp = true, description = "List the users of the instance")
public class UsersListCommand extends PagedListCommand<UserResponse> {

    @Override
    protected List<UserResponse> fetch(AhemApi api, String authorization, int page, int size) {
        return api.users(authorization, page, size);
    }

    @Override
    protected Map<String, Object> row(UserResponse item) {
        return fields(item);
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
