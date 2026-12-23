package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.AeshRuntimeRunner;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Argument;
import org.aesh.util.completer.ShellCompletionGenerator.ShellType;

@CommandDefinition(generateHelp = true, name = "completion", description = "Print a shell completion script: bash or zsh")
public class CompletionCommand implements Command<CommandInvocation> {

    @Argument(description = "bash or zsh")
    String shell;

    @Override
    public CommandResult execute(CommandInvocation invocation) {
        ShellType type = switch (shell == null ? "" : shell) {
            case "bash" -> ShellType.BASH;
            case "zsh" -> ShellType.ZSH;
            default -> null;
        };
        if (type == null) {
            System.err.println("{\"error\":true,\"status\":0,\"title\":\"Usage error\",\"detail\":\"Pass bash or zsh\"}");
            return CommandResult.USAGE_ERROR;
        }
        return AeshRuntimeRunner.builder().command(AhemRootCommand.class).generateCompletion(type)
                .completionProgramName("ahem").execute();
    }
}
