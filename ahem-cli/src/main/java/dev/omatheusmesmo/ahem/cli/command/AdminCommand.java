package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "admin", description = "Administer the server from its host, without a server or an API key", groupCommands = {
        HashPasswordCommand.class })
public class AdminCommand extends GroupCommand {
}
