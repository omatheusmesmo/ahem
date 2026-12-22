package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.function.UnaryOperator;

import org.aesh.AeshConsoleRunner;
import org.aesh.AeshRuntimeRunner;
import org.aesh.AeshRuntimeRunner.AnsiMode;
import org.aesh.AeshRuntimeRunner.UsageErrorMode;
import org.aesh.command.settings.SettingsBuilder;

import dev.omatheusmesmo.ahem.cli.command.AccountsCommand;
import dev.omatheusmesmo.ahem.cli.command.AgendaCommand;
import dev.omatheusmesmo.ahem.cli.command.AhemRootCommand;
import dev.omatheusmesmo.ahem.cli.command.AuthCommand;
import dev.omatheusmesmo.ahem.cli.command.CalendarCommand;
import dev.omatheusmesmo.ahem.cli.command.CompletionCommand;
import dev.omatheusmesmo.ahem.cli.command.InfoCommand;
import dev.omatheusmesmo.ahem.cli.command.KeysCommand;
import dev.omatheusmesmo.ahem.cli.command.KitCommand;
import dev.omatheusmesmo.ahem.cli.command.McpCommand;
import dev.omatheusmesmo.ahem.cli.command.MediaCommand;
import dev.omatheusmesmo.ahem.cli.command.PubCommand;
import dev.omatheusmesmo.ahem.cli.command.SeriesCommand;
import dev.omatheusmesmo.ahem.cli.command.SessionsCommand;
import dev.omatheusmesmo.ahem.cli.command.SkillCommand;
import dev.omatheusmesmo.ahem.cli.command.TasksCommand;
import dev.omatheusmesmo.ahem.cli.command.VersionCommand;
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
        return AeshRuntimeRunner.builder().command(AhemRootCommand.class).args(args).ansiMode(ansi)
                .usageErrorMode(UsageErrorMode.HINT_ONLY).execute().getExitCode();
    }

    private int interactive() throws IOException {
        Files.createDirectories(store.historyFile().getParent());
        AeshConsoleRunner.builder().commands(VersionCommand.class, InfoCommand.class, AuthCommand.class,
                AccountsCommand.class, MediaCommand.class, SeriesCommand.class, PubCommand.class,
                CalendarCommand.class, TasksCommand.class, AgendaCommand.class, KitCommand.class, KeysCommand.class,
                SessionsCommand.class, SkillCommand.class, McpCommand.class, CompletionCommand.class).settings(
                        SettingsBuilder.builder().historyFile(store.historyFile().toFile()).build())
                .prompt("ahem> ").addExitCommand().start();
        return 0;
    }
}
