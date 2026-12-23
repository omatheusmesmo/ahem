package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "network-apps", generateHelp = true, description = "Manage your own developer apps", groupCommands = {
        NetworkAppsListCommand.class, NetworkAppsSetCommand.class, NetworkAppsRemoveCommand.class })
public class NetworkAppsCommand extends GroupCommand {
}
