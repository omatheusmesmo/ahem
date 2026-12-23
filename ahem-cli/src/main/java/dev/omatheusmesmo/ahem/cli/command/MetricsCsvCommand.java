package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "csv", description = "Export series metrics as CSV")
public class MetricsCsvCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "out", description = "Write CSV to this file instead of stdout")
    String out;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String slug = MetricsCommand.requireSeries(series);
        String csv = session.api().call(session.settings(), (api, auth) -> api.seriesMetricsCsv(auth, slug));
        if (out == null || out.isBlank()) {
            System.out.print(csv);
            return;
        }
        try {
            Path target = Path.of(out.trim());
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(target, csv, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0, "Failed to write CSV", e.getMessage());
        }
    }
}
