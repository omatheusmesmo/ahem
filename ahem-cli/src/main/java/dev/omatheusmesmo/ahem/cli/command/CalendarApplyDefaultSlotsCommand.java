package dev.omatheusmesmo.ahem.cli.command;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "apply-default-slots", description = "Assign default posting slots to unscheduled posts")
public class CalendarApplyDefaultSlotsCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "start", description = "Start date (yyyy-MM-dd)", required = true)
    String start;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String slug = CalendarCommand.requireSeries(series);
        LocalDate startDate = CalendarCommand.parseDate(start, "--start");
        ApplyDefaultSlotsResponse response = session.api().call(session.settings(),
                (api, auth) -> api.applyDefaultSlots(auth, slug, new ApplyDefaultSlotsRequest(startDate)));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("scheduled", response.scheduled());
        session.output().print(fields);
    }
}
