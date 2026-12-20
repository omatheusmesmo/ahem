package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "auth", description = "Store, verify and remove the API key", groupCommands = {
        AuthSetCommand.class, AuthCheckCommand.class, AuthClearCommand.class })
public class AuthCommand extends GroupCommand {
}
