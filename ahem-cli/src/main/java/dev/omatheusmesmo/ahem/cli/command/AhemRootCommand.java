package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;

@CommandDefinition(name = "ahem", description = "Drive an Ahem server from a terminal", groupCommands = {
        VersionCommand.class, InfoCommand.class, WhoamiCommand.class, AuthCommand.class, ConfigCommand.class,
        AccountsCommand.class,
        MediaCommand.class, SeriesCommand.class, PubCommand.class, CalendarCommand.class, TasksCommand.class,
        AgendaCommand.class, MetricsCommand.class, KitCommand.class, KeysCommand.class, AuditCommand.class,
        SessionsCommand.class,
        AdminCommand.class, MeCommand.class, LockdownCommand.class, CompletionCommand.class })
public class AhemRootCommand extends GroupCommand {
}
