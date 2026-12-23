package dev.omatheusmesmo.ahem.cli.command;

import java.util.UUID;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.cli.CliException;

@CommandDefinition(generateHelp = true, name = "keys", description = "Manage API keys", groupCommands = {
        KeysCreateCommand.class, KeysListCommand.class, KeysRevokeCommand.class })
public class KeysCommand extends GroupCommand {

    static UUID parseId(String value) throws CliException {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw CliException.usage("Invalid id: " + value);
        }
    }
}
