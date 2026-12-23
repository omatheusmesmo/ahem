package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "kit", description = "Scan and import local publishing kits", groupCommands = {
        KitScanCommand.class, KitImportCommand.class })
public class KitCommand extends GroupCommand {
}
