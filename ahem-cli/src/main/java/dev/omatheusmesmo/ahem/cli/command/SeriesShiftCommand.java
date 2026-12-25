package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;
import dev.omatheusmesmo.ahem.api.ShiftedPublicationResponse;
import dev.omatheusmesmo.ahem.api.SkippedPublicationResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "shift", description = "Move every publication of a series from a date on by a number of days")
public class SeriesShiftCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Argument(description = "Series slug", completer = SeriesSlugCompleter.class)
    String slug;

    @Option(name = "from", description = "First day to move (yyyy-MM-dd), in the time zone of the series", required = true)
    String from;

    @Option(name = "by", description = "Days to move, negative to go back; quiet weekdays are not counted", required = true)
    String by;

    @Option(name = "keep-approved", hasValue = false, description = "Keep approved publications approved; needs the approver role")
    boolean keepApproved;

    @Option(name = "yes", hasValue = false, description = "Skip the interactive confirmation prompt")
    boolean yes;

    @Option(name = YouTubeApproval.OPTION, description = "With --keep-approved, " + YouTubeApproval.DESCRIPTION)
    String madeForKids;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (slug == null || slug.isBlank()) {
            throw CliException.usage("Give the slug of the series");
        }
        if (!keepApproved && madeForKids != null) {
            throw CliException.usage("--made-for-kids is only used with --keep-approved");
        }
        LocalDate start = parseDate(from);
        int days = parseDays(by);
        Console console = System.console();
        Confirmation.requireTerminalOrYes(console, yes, "shift");
        YouTubeApproval youTube = YouTubeApproval.of(madeForKids);

        SeriesShiftResponse plan = send(session, new SeriesShiftRequest(start, days, false, keepApproved, null));
        ZoneId zone = PubCommand.parseZone(plan.timezone());
        printPlan(plan, zone);
        if (plan.blocked()) {
            session.output().print(fields(plan, zone));
            throw new CliException(CliException.BLOCKED, 0, "Blocked by findings",
                    "Nothing was moved: see the findings of severity ERROR");
        }
        youTube.review(keptOnYouTube(plan), Confirmation.terminal(console));
        if (!yes && !Confirmation.ask(console, "Move " + plan.publications().size() + " publication(s)?")) {
            session.output().print(fields(plan, zone));
            return;
        }
        SeriesShiftResponse applied = send(session,
                new SeriesShiftRequest(start, days, true, keepApproved, plan.confirmationHash()));
        session.output().print(fields(applied, zone));
    }

    private SeriesShiftResponse send(Session session, SeriesShiftRequest request) throws CliException {
        return session.api().call(session.settings(), (api, auth) -> api.shiftSeries(auth, slug, request));
    }

    private static LocalDate parseDate(String raw) throws CliException {
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException invalid) {
            throw CliException.usage("--from takes a date as yyyy-MM-dd");
        }
    }

    private static int parseDays(String raw) throws CliException {
        try {
            int days = Integer.parseInt(raw.strip());
            if (days != 0) {
                return days;
            }
        } catch (NumberFormatException invalid) {
            throw CliException.usage("--by takes a whole number of days");
        }
        throw CliException.usage("--by takes a number of days other than zero");
    }

    private static Map<UUID, Boolean> keptOnYouTube(SeriesShiftResponse plan) {
        Map<UUID, Boolean> kept = new LinkedHashMap<>();
        plan.publications().stream()
                .filter(publication -> "youtube".equals(publication.network())
                        && "APPROVED".equals(publication.statusAfter()))
                .forEach(publication -> kept.put(publication.id(), publication.madeForKids()));
        return kept;
    }

    private static void printPlan(SeriesShiftResponse plan, ZoneId zone) {
        System.err.println("old time  new time  status after  network  id");
        for (ShiftedPublicationResponse publication : plan.publications()) {
            System.err.println(PubCommand.formatTableTime(publication.scheduledAt(), zone)
                    + "  " + PubCommand.formatTableTime(publication.newScheduledAt(), zone)
                    + "  " + publication.statusAfter()
                    + "  " + publication.network()
                    + ("youtube".equals(publication.network()) ? YouTubeApproval.label(publication.madeForKids()) : "")
                    + "  " + publication.id());
        }
        for (SkippedPublicationResponse skipped : plan.skipped()) {
            System.err.println("Not moved: " + PubCommand.formatTableTime(skipped.scheduledAt(), zone)
                    + "  " + skipped.status() + "  " + skipped.network() + "  " + skipped.id());
        }
        plan.needsApproval().forEach(id -> System.err.println("Needs approval again: " + id));
        for (CalendarFindingResponse finding : plan.findings()) {
            System.err.println(finding.severity() + "  " + finding.rule() + "  " + finding.message());
        }
    }

    private static Map<String, Object> fields(SeriesShiftResponse shift, ZoneId zone) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("applied", shift.applied());
        fields.put("publications", shift.publications().stream()
                .map(publication -> publicationFields(publication, zone))
                .toList());
        fields.put("skipped", shift.skipped().stream()
                .map(skipped -> skipped.id() + " " + skipped.status())
                .toList());
        fields.put("needsApproval", shift.needsApproval().stream().map(UUID::toString).toList());
        fields.put("findings", findingMessages(shift.findings()));
        return fields;
    }

    private static List<String> findingMessages(List<CalendarFindingResponse> findings) {
        return findings.stream().map(finding -> finding.severity() + " " + finding.message()).toList();
    }

    private static Map<String, Object> publicationFields(ShiftedPublicationResponse publication, ZoneId zone) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", publication.id().toString());
        fields.put("from", PubCommand.formatIso(publication.scheduledAt(), zone));
        fields.put("to", PubCommand.formatIso(publication.newScheduledAt(), zone));
        fields.put("status", publication.statusAfter());
        return fields;
    }
}
