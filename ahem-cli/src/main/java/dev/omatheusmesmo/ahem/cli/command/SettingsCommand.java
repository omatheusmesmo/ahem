package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "settings", generateHelp = true, description = "Your X monthly budget and notify webhook", groupCommands = {
        SettingsShowCommand.class, SettingsSetCommand.class })
public class SettingsCommand extends GroupCommand {
}
