package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "series", description = "List and inspect content series", groupCommands = {
        SeriesListCommand.class, SeriesGetCommand.class })
public class SeriesCommand extends GroupCommand {
}
