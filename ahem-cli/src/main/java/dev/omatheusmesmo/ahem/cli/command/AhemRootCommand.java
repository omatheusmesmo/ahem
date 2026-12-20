package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "ahem", description = "Drive an Ahem server from a terminal", groupCommands = {
        VersionCommand.class, InfoCommand.class, AuthCommand.class, CompletionCommand.class })
public class AhemRootCommand extends GroupCommand {
}
