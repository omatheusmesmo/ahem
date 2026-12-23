package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "media", description = "Upload and inspect media assets", groupCommands = {
        MediaUploadCommand.class, MediaListCommand.class, MediaGetCommand.class })
public class MediaCommand extends GroupCommand {
}
