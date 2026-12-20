package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "media", description = "Upload and inspect media assets", groupCommands = {
        MediaUploadCommand.class, MediaListCommand.class, MediaGetCommand.class })
public class MediaCommand extends GroupCommand {
}
