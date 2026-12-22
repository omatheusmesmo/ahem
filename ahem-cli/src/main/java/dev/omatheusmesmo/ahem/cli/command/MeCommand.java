package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "me", generateHelp = true, description = "Settings of your own account", groupCommands = {
        NetworkAppsCommand.class, SettingsCommand.class })
public class MeCommand extends GroupCommand {
}
