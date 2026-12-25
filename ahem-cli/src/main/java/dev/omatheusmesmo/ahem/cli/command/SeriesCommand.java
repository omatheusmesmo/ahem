package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "series", description = "List, create and update content series", groupCommands = {
        SeriesListCommand.class, SeriesGetCommand.class, SeriesCreateCommand.class, SeriesUpdateCommand.class })
public class SeriesCommand extends GroupCommand {
}
