package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.cli.CliException;

@CommandDefinition(generateHelp = true, name = "accounts", description = "Manage connected social accounts", groupCommands = {
        AccountsListCommand.class, AccountsGetCommand.class, AccountsConnectCommand.class,
        AccountsConnectTokenCommand.class, AccountsHealthCommand.class, AccountsRemoveCommand.class })
public class AccountsCommand extends GroupCommand {

    static Map<String, Object> fields(AccountResponse account) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", account.id().toString());
        fields.put("network", account.network());
        fields.put("externalId", account.externalId());
        fields.put("handle", account.handle());
        fields.put("displayName", account.displayName());
        fields.put("status", account.status());
        fields.put("longPosts", account.longPosts());
        fields.put("createdAt", account.createdAt() == null ? null : account.createdAt().toString());
        fields.put("updatedAt", account.updatedAt() == null ? null : account.updatedAt().toString());
        return fields;
    }

    static UUID parseId(String value) throws CliException {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw CliException.usage("Invalid id: " + value);
        }
    }
}
