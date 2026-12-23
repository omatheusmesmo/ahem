package dev.omatheusmesmo.ahem.cli.command;

import java.time.LocalDate;
import java.util.List;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "validate", description = "Validate scheduling rules for a series")
public class CalendarValidateCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "from", description = "Start date (yyyy-MM-dd)")
    String from;

    @Option(name = "to", description = "End date (yyyy-MM-dd)")
    String to;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String slug = CalendarCommand.requireSeries(series);
        LocalDate fromDate = CalendarCommand.parseOptionalDate(from, "--from");
        LocalDate toDate = CalendarCommand.parseOptionalDate(to, "--to");
        String fromParam = fromDate == null ? null : fromDate.toString();
        String toParam = toDate == null ? null : toDate.toString();

        List<CalendarFindingResponse> findings = session.api().call(session.settings(),
                (api, auth) -> api.validateCalendar(auth, slug, fromParam, toParam));
        session.output().printList(findings.stream().map(CalendarCommand::findingFields).toList());
    }
}
