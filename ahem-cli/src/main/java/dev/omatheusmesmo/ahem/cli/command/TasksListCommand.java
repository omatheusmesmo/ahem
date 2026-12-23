package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "list", description = "List manual tasks")
public class TasksListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "status", description = "Filter by status (OPEN, DONE, DISMISSED)")
    String status;

    @Option(name = "series", description = "Filter by series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "page", description = "Page number", defaultValue = "0")
    int page;

    @Option(name = "size", description = "Page size", defaultValue = "50")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String statusParam = blankToNull(status);
        String seriesParam = blankToNull(series);
        List<ManualTaskResponse> tasks = session.api().call(session.settings(),
                (api, auth) -> api.tasks(auth, statusParam, seriesParam, page, size));
        session.output().printList(tasks.stream().map(TasksCommand::taskFields).toList());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
