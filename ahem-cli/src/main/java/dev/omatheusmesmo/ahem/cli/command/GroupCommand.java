package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.Command;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;

abstract class GroupCommand implements Command<CommandInvocation> {

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        System.err.println(invocation.getHelpInfo());
        return CommandResult.USAGE_ERROR;
    }
}
