package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;

import org.aesh.AeshRuntimeRunner;
import org.aesh.AeshRuntimeRunner.AnsiMode;
import org.aesh.AeshRuntimeRunner.UsageErrorMode;
import org.aesh.command.ArgumentsSection;
import org.aesh.command.impl.registry.AeshCommandRegistryBuilder;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.registry.CommandRegistry;
import org.aesh.command.registry.CommandRegistryException;
import org.aesh.command.settings.SettingsBuilder;
import org.aesh.console.ReadlineConsole;

import dev.omatheusmesmo.ahem.cli.command.AccountsCommand;
import dev.omatheusmesmo.ahem.cli.command.AgendaCommand;
import dev.omatheusmesmo.ahem.cli.command.AhemRootCommand;
import dev.omatheusmesmo.ahem.cli.command.AuthCommand;
import dev.omatheusmesmo.ahem.cli.command.CalendarCommand;
import dev.omatheusmesmo.ahem.cli.command.CompletionCommand;
import dev.omatheusmesmo.ahem.cli.command.ExitShellCommand;
import dev.omatheusmesmo.ahem.cli.command.InfoCommand;
import dev.omatheusmesmo.ahem.cli.command.KeysCommand;
import dev.omatheusmesmo.ahem.cli.command.KitCommand;
import dev.omatheusmesmo.ahem.cli.command.McpCommand;
import dev.omatheusmesmo.ahem.cli.command.MediaCommand;
import dev.omatheusmesmo.ahem.cli.command.PostCommand;
import dev.omatheusmesmo.ahem.cli.command.PubCommand;
import dev.omatheusmesmo.ahem.cli.command.RulesCommand;
import dev.omatheusmesmo.ahem.cli.command.SeriesCommand;
import dev.omatheusmesmo.ahem.cli.command.SessionsCommand;
import dev.omatheusmesmo.ahem.cli.command.SkillCommand;
import dev.omatheusmesmo.ahem.cli.command.TasksCommand;
import dev.omatheusmesmo.ahem.cli.command.VersionCommand;
import dev.omatheusmesmo.ahem.cli.command.WhoamiCommand;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;

@QuarkusMain
public class AhemCli implements QuarkusApplication {

    private final SettingsStore store;

    private final JqMapper mapper;

    public AhemCli(SettingsStore store, JqMapper mapper) {
        this.store = store;
        this.mapper = mapper;
    }

    @Override
    public int run(String... args) {
        return CliFailures.guard(() -> dispatch(args), failure -> {
            boolean verbose = Arrays.asList(args).contains("--verbose") || Arrays.asList(args).contains("-v");
            return CliFailures.report(new CliOutput(mapper, false, false), failure, verbose,
                    UnaryOperator.identity());
        });
    }

    private int dispatch(String[] args) throws IOException {
        if (args.length == 0 && System.console() != null && System.console().isTerminal()) {
            return interactive();
        }
        AnsiMode ansi = Arrays.asList(args).contains("--no-color") ? AnsiMode.OFF : AnsiMode.AUTO;
        return AeshRuntimeRunner.builder().command(AhemRootCommand.class).args(versionOptionAsCommand(args))
                .ansiMode(ansi).argumentsSectionDefault(ArgumentsSection.LAST)
                .usageErrorMode(UsageErrorMode.HINT_ONLY).execute().getExitCode();
    }

    /** {@code ahem --version} runs {@code ahem version}, so both print the same document. */
    private static String[] versionOptionAsCommand(String[] args) {
        if (args.length == 0 || !args[0].equals("--version")) {
            return args;
        }
        String[] command = args.clone();
        command[0] = "version";
        return command;
    }

    private int interactive() throws IOException {
        Files.createDirectories(store.historyFile().getParent());
        console(store.historyFile(), SettingsBuilder.builder()).start();
        return 0;
    }

    /** The interactive shell. A line that carries an authenticator code is never recorded in its history. */
    static ReadlineConsole console(Path historyFile, SettingsBuilder<CommandInvocation> settings) {
        try {
            CommandRegistry<CommandInvocation> registry = AeshCommandRegistryBuilder.<CommandInvocation> builder()
                    .commands(VersionCommand.class, InfoCommand.class, WhoamiCommand.class,
                            AuthCommand.class, AccountsCommand.class,
                            MediaCommand.class, SeriesCommand.class, PostCommand.class, PubCommand.class,
                            CalendarCommand.class, TasksCommand.class, AgendaCommand.class, RulesCommand.class,
                            KitCommand.class, KeysCommand.class, SessionsCommand.class, SkillCommand.class,
                            McpCommand.class, CompletionCommand.class, ExitShellCommand.class)
                    .create();
            ReadlineConsole console = new ReadlineConsole(settings
                    .commandRegistry(registry)
                    .historyFile(historyFile.toFile())
                    .build());
            console.setOnReadyCallback(() -> console.getHistory().setIgnorePatterns(List.of("*--totp*")));
            console.setPrompt("ahem> ");
            return console;
        } catch (CommandRegistryException e) {
            throw new IllegalStateException("Could not build the interactive shell", e);
        }
    }
}
