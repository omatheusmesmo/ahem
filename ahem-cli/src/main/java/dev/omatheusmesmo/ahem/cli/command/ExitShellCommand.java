package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;

@CommandDefinition(generateHelp = true, name = "exit", aliases = { "quit" }, description = "Leave the shell")
public class ExitShellCommand implements Command<CommandInvocation> {

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        invocation.stop();
        return CommandResult.SUCCESS;
    }
}
