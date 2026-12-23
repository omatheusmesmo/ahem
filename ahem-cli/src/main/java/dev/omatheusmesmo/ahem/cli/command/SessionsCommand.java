package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "sessions", description = "List and revoke web sessions (administrators)", groupCommands = {
        SessionsListCommand.class, SessionsRevokeCommand.class })
public class SessionsCommand extends GroupCommand {
}
