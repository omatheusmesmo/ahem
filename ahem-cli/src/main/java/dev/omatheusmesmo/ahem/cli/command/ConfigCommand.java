package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "config", description = "Inspect and update the global CLI configuration file", groupCommands = {
        ConfigPathCommand.class, ConfigShowCommand.class, ConfigGetCommand.class, ConfigSetCommand.class,
        ConfigUnsetCommand.class })
public class ConfigCommand extends GroupCommand {
}
