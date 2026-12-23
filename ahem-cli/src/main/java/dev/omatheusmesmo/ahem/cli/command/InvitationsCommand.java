package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "invitations", generateHelp = true, description = "Invite people and manage their invitations", groupCommands = {
        InvitationsCreateCommand.class, InvitationsListCommand.class, InvitationsRevokeCommand.class })
public class InvitationsCommand extends GroupCommand {
}
