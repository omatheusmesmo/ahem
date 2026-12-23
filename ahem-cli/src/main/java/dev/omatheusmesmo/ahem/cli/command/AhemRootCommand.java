package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(generateHelp = true, name = "ahem", description = "Drive an Ahem server from a terminal", groupCommands = {
        VersionCommand.class, InfoCommand.class, WhoamiCommand.class, AuthCommand.class, ConfigCommand.class,
        AccountsCommand.class,
        MediaCommand.class, SeriesCommand.class, PostCommand.class, PubCommand.class, CalendarCommand.class, TasksCommand.class,
        AgendaCommand.class, RulesCommand.class, MetricsCommand.class, KitCommand.class, KeysCommand.class,
        AuditCommand.class, SessionsCommand.class, AdminCommand.class, MeCommand.class, LockdownCommand.class,
        SkillCommand.class, McpCommand.class, CompletionCommand.class })
public class AhemRootCommand extends GroupCommand {
}
