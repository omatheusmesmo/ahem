package dev.omatheusmesmo.ahem.cli.command;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.CalendarDayResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "show", description = "Show the calendar for a series")
public class CalendarShowCommand extends AhemCommand {

    private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ofPattern("HH:mm");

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

        CalendarResponse calendar = session.api().call(session.settings(),
                (api, auth) -> api.calendar(auth, slug, fromParam, toParam));
        if (!options.table()) {
            session.output().print(CalendarCommand.calendarMap(calendar));
            return;
        }

        ZoneId zone = PubCommand.resolveSeriesZone(session, slug);
        Map<UUID, PublicationResponse> publications = fetchPublications(session, slug);
        printTable(session, calendar, publications, zone);
    }

    private static Map<UUID, PublicationResponse> fetchPublications(Session session, String slug) throws CliException {
        Map<UUID, PublicationResponse> byId = new LinkedHashMap<>();
        String cursor = null;
        do {
            String currentCursor = cursor;
            PublicationPageResponse page = session.api().call(session.settings(),
                    (api, auth) -> api.publications(auth, null, null, slug, null, null, currentCursor, 100, null));
            if (page.items() != null) {
                for (PublicationResponse publication : page.items()) {
                    byId.put(publication.id(), publication);
                }
            }
            cursor = page.nextCursor();
        } while (cursor != null && !cursor.isBlank());
        return byId;
    }

    private static void printTable(
            Session session,
            CalendarResponse calendar,
            Map<UUID, PublicationResponse> publications,
            ZoneId zone) {
        Set<String> networks = new LinkedHashSet<>();
        for (PublicationResponse publication : publications.values()) {
            if (publication.network() != null) {
                networks.add(publication.network());
            }
        }
        Map<LocalDate, List<CalendarFindingResponse>> findingsByDate = new LinkedHashMap<>();
        for (CalendarFindingResponse finding : calendar.findings()) {
            findingsByDate.computeIfAbsent(finding.date(), ignored -> new ArrayList<>()).add(finding);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (CalendarDayResponse day : calendar.days()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", day.date().toString());
            Map<String, List<String>> cells = new LinkedHashMap<>();
            for (String network : networks) {
                cells.put(network, new ArrayList<>());
            }
            for (UUID publicationId : day.publicationIds()) {
                PublicationResponse publication = publications.get(publicationId);
                if (publication == null || publication.network() == null) {
                    continue;
                }
                String time = publication.scheduledAt() == null
                        ? "--:--"
                        : LOCAL_TIME.format(publication.scheduledAt().atZone(zone));
                cells.computeIfAbsent(publication.network(), ignored -> new ArrayList<>())
                        .add(time + " " + publication.status());
            }
            for (String network : networks) {
                List<String> entries = cells.getOrDefault(network, List.of());
                row.put(network, entries.isEmpty() ? "-" : String.join(", ", entries));
            }
            List<CalendarFindingResponse> dayFindings = findingsByDate.getOrDefault(day.date(), List.of());
            String markers = dayFindings.stream()
                    .map(f -> f.rule() + "(" + f.severity() + ")")
                    .collect(Collectors.joining(", "));
            row.put("findings", markers.isEmpty() ? "-" : markers);
            rows.add(row);
        }

        session.output().printList(rows);
        for (CalendarFindingResponse finding : calendar.findings()) {
            System.out.println("finding  " + finding.severity() + "  " + finding.rule()
                    + "  " + (finding.date() == null ? "-" : finding.date()) + "  " + finding.message());
        }
    }
}
