package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "composition", description = "Inspect the stored composition of a post", groupCommands = {
        PostCompositionGetCommand.class })
public class PostCompositionCommand extends GroupCommand {
}
