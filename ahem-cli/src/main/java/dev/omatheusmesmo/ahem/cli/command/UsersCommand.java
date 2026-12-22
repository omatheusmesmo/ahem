package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "users", generateHelp = true, description = "List, disable, enable and delete users", groupCommands = {
        UsersListCommand.class, UsersDisableCommand.class, UsersEnableCommand.class,
        UsersDeleteCommand.class })
public class UsersCommand extends GroupCommand {
}
