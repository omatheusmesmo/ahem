package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.BulkApproveResponse;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.ReviewedPublication;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "approve", description = "Approve one or more publications or a series window")
public class PubApproveCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Arguments(arity = "0..*", description = "Publication ids to approve")
    List<String> ids;

    @Option(name = "series", description = "Approve scheduled publications in a series", completer = SeriesSlugCompleter.class)
    String series;

    @Option(name = "from", description = "Start timestamp for --series (ISO-8601 or yyyy-MM-dd)")
    String from;

    @Option(name = "to", description = "End timestamp for --series (ISO-8601 or yyyy-MM-dd)")
    String to;

    @Option(name = "force", hasValue = false, description = "Approve even if calendar validation has warnings")
    boolean force;

    @Option(name = "yes", hasValue = false, description = "Skip interactive confirmation prompt")
    boolean yes;

    @Option(name = YouTubeApproval.OPTION, description = YouTubeApproval.DESCRIPTION)
    String madeForKids;

    @Option(name = "totp", description = "Current authenticator code; asked for on a terminal when left out")
    String totp;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        boolean hasIds = ids != null && !ids.isEmpty();
        boolean hasSeries = series != null && !series.isBlank();
        if (hasIds == hasSeries) {
            throw CliException.usage("Pass either publication ids or --series <slug>");
        }

        Console console = System.console();
        boolean tty = console != null && console.isTerminal();
        if (!tty && !yes) {
            throw CliException.usage("Refusing to approve without a TTY; pass --yes to confirm");
        }

        YouTubeApproval youTube = YouTubeApproval.of(madeForKids);

        List<UUID> publicationIds = hasIds ? parseIds(ids) : List.of();
        ZoneId zone = hasSeries ? PubCommand.resolveSeriesZone(session, series) : ZoneOffset.UTC;
        OffsetDateTime fromTime = PubCommand.parseFilterTimestamp(from, "--from", zone, false);
        OffsetDateTime toTime = PubCommand.parseFilterTimestamp(to, "--to", zone, true);

        List<PublicationResponse> previews = hasIds
                ? fetchByIds(session, publicationIds)
                : fetchBySeries(session, series.strip(), fromTime, toTime);
        printSummary(previews, zone);
        youTube.review(previews, tty);

        if (!yes && !confirm(console, previews.size())) {
            Map<String, Object> aborted = new LinkedHashMap<>();
            aborted.put("approved", false);
            aborted.put("count", 0);
            session.output().print(aborted);
            return;
        }

        if (hasIds && publicationIds.size() == 1) {
            UUID id = publicationIds.getFirst();
            long version = previews.getFirst().version();
            PublicationResponse approved = session.api().call(session.settings(),
                    (api, auth) -> api.approvePublication(auth, id, version, force));
            session.output().print(PubCommand.fields(approved, zone, options.table()));
            System.err.println("Approved " + approved.network() + " publication " + approved.id() + ", scheduled for "
                    + PubCommand.formatIso(approved.scheduledAt(), zone)
                    + ". To stop it: ahem pub unapprove " + approved.id());
            return;
        }

        BulkApproveRequest request = new BulkApproveRequest(
                hasIds ? publicationIds : null,
                hasSeries ? series.strip() : null,
                fromTime,
                toTime,
                force,
                previews.stream()
                        .map(preview -> new ReviewedPublication(preview.id(), preview.version()))
                        .toList());
        BulkApproveResponse response = StepUp.send(totp, code -> session.api().call(session.settings(),
                (api, auth) -> api.bulkApprove(auth, code, request)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("approvedIds", response.approvedIds().stream().map(UUID::toString).toList());
        out.put("count", response.count());
        session.output().print(out);
        System.err.println("Approved " + response.count() + " publication(s).");
    }

    private static List<UUID> parseIds(List<String> rawIds) throws CliException {
        List<UUID> parsed = new ArrayList<>();
        for (String raw : rawIds) {
            parsed.add(PubCommand.parseId(raw));
        }
        return parsed;
    }

    private static List<PublicationResponse> fetchByIds(Session session, List<UUID> ids) throws CliException {
        List<PublicationResponse> results = new ArrayList<>();
        for (UUID id : ids) {
            results.add(session.api().call(session.settings(), (api, auth) -> api.publication(auth, id)));
        }
        return results;
    }

    private static List<PublicationResponse> fetchBySeries(
            Session session,
            String seriesSlug,
            OffsetDateTime from,
            OffsetDateTime to) throws CliException {
        List<PublicationResponse> results = new ArrayList<>();
        String fromParam = from == null ? null : from.toString();
        String toParam = to == null ? null : to.toString();
        String cursor = null;
        do {
            String currentCursor = cursor;
            PublicationPageResponse page = session.api().call(session.settings(),
                    (api, auth) -> api.publications(auth, "SCHEDULED", null, seriesSlug, fromParam, toParam,
                            currentCursor, 100, null));
            if (page.items() != null) {
                results.addAll(page.items());
            }
            cursor = page.nextCursor();
        } while (cursor != null && !cursor.isBlank());
        return results;
    }

    private static void printSummary(List<PublicationResponse> publications, ZoneId zone) {
        if (publications.isEmpty()) {
            System.err.println("No scheduled publications matched.");
            return;
        }
        for (PublicationResponse publication : publications) {
            String aiLabel = publication.aiGenerated() ? "ai=yes" : "ai=no";
            System.err.println(publication.network()
                    + "  " + publication.format()
                    + "  " + PubCommand.formatTableTime(publication.scheduledAt(), zone)
                    + "  " + aiLabel
                    + YouTubeApproval.label(publication)
                    + "  " + PubCommand.preview(publication));
        }
    }

    private static boolean confirm(Console console, int count) {
        String answer = console.readLine("Approve %d publication(s)? [y/N]: ", count);
        if (answer == null) {
            return false;
        }
        String normalized = answer.strip().toLowerCase(Locale.ROOT);
        return "y".equals(normalized) || "yes".equals(normalized);
    }
}
