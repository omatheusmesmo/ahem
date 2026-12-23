package dev.omatheusmesmo.ahem.cli.command;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "list", description = "List publications")
public class PubListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "status", description = "Filter by status", completer = StatusCompleter.class)
    String status;

    @Option(name = "network", description = "Filter by network", completer = NetworkCompleter.class)
    String network;

    @Option(name = "series", description = "Filter by series slug", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "from", description = "Start timestamp (ISO-8601 or yyyy-MM-dd)")
    String from;

    @Option(name = "to", description = "End timestamp (ISO-8601 or yyyy-MM-dd)")
    String to;

    @Option(name = "cursor", description = "Pagination cursor from a previous call")
    String cursor;

    @Option(name = "size", description = "Page size", defaultValue = "20")
    int size;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (size < 1) {
            throw CliException.usage("--size must be at least 1");
        }
        ZoneId zone = PubCommand.resolveSeriesZone(session, series);
        OffsetDateTime fromTime = PubCommand.parseFilterTimestamp(from, "--from", zone, false);
        OffsetDateTime toTime = PubCommand.parseFilterTimestamp(to, "--to", zone, true);
        String fromParam = fromTime == null ? null : fromTime.toString();
        String toParam = toTime == null ? null : toTime.toString();

        PublicationPageResponse page = session.api().call(session.settings(),
                (api, auth) -> api.publications(auth, status, network, series, fromParam, toParam, cursor, size));
        boolean table = options.table();
        if (table) {
            List<Map<String, Object>> rows = page.items().stream()
                    .map(publication -> PubCommand.summaryRow(publication, zone, true))
                    .toList();
            session.output().printList(rows);
            return;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", page.items().stream()
                .map(publication -> PubCommand.fields(publication, zone, false))
                .toList());
        out.put("nextCursor", page.nextCursor());
        session.output().print(out);
    }
}
