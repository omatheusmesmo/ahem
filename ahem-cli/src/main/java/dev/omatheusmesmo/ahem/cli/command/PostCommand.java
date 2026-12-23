package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "post", description = "Compose a post once for several networks", groupCommands = {
        PostComposeCommand.class, PostCompositionCommand.class })
public class PostCommand extends GroupCommand {
}
