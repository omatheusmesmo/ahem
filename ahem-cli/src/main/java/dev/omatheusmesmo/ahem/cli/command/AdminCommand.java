package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "admin", generateHelp = true, description = "Administer the instance: users and invitations as an instance administrator, and the admin password hash offline", groupCommands = {
        UsersCommand.class, InvitationsCommand.class, HashPasswordCommand.class })
public class AdminCommand extends GroupCommand {
}
