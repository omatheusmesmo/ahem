package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "skill", description = "Install the Ahem Agent Skill shipped with this CLI", groupCommands = {
        SkillInstallCommand.class, SkillShowCommand.class, SkillPathCommand.class, SkillUninstallCommand.class })
public class SkillCommand extends GroupCommand {
}
