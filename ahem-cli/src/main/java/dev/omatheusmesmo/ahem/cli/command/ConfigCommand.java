package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "config", description = "Inspect and update the global CLI configuration file; its proxy section (headers and token command for a proxy in front of the server) is edited by hand, see config path", groupCommands = {
        ConfigPathCommand.class, ConfigShowCommand.class, ConfigGetCommand.class, ConfigSetCommand.class,
        ConfigUnsetCommand.class, ProfileCommand.class })
public class ConfigCommand extends GroupCommand {
}
