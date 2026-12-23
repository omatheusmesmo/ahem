package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "profile", generateHelp = true, description = "Manage named profiles: a server and a reference to an API key, selected with --profile", groupCommands = {
        ProfileSetCommand.class, ProfileListCommand.class, ProfileRemoveCommand.class })
public class ProfileCommand extends GroupCommand {
}
