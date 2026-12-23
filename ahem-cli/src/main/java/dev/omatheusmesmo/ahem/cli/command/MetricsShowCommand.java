package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "show", description = "Show collected metrics for a series at the main checkpoint")
public class MetricsShowCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String slug = MetricsCommand.requireSeries(series);
        SeriesMetricsResponse response = session.api().call(session.settings(),
                (api, auth) -> api.seriesMetrics(auth, slug));
        if (options.table()) {
            session.output().printList(response.rows().stream().map(MetricsCommand::rowFields).toList());
            if (response.derivedMetricsDisclosure() != null && !response.derivedMetricsDisclosure().isBlank()) {
                System.out.println(response.derivedMetricsDisclosure());
            }
            return;
        }
        session.output().print(MetricsCommand.seriesMap(response));
    }
}
