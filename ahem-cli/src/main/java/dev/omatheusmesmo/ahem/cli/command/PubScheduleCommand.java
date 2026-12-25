package dev.omatheusmesmo.ahem.cli.command;

import java.io.Console;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "schedule", description = "Schedule a draft or scheduled publication; with --approve also move an approved one")
public class PubScheduleCommand extends AhemCommand {

    private static final DateTimeFormatter SPACE_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter SPACE_LOCAL_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Mixin
    GlobalOptions options;

    @Argument(description = "Publication id")
    String id;

    @Option(name = "at", description = "ISO-8601 offset timestamp or local date-time", required = true)
    String at;

    @Option(name = "zone", description = "Optional IANA time zone for local date-time")
    String zone;

    @Option(name = "approve", hasValue = false, description = "Approve in the same step; needs the approver role")
    boolean approve;

    @Option(name = "force", hasValue = false, description = "With --approve, approve even if calendar validation reports errors")
    boolean force;

    @Option(name = "yes", hasValue = false, description = "With --approve, skip the interactive confirmation prompt")
    boolean yes;

    @Option(name = YouTubeApproval.OPTION, description = "With --approve, " + YouTubeApproval.DESCRIPTION)
    String madeForKids;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (!approve && (force || yes || madeForKids != null)) {
            throw CliException.usage("--force, --yes and --made-for-kids are only used with --approve");
        }
        Console console = System.console();
        boolean tty = console != null && console.isTerminal();
        if (approve && !yes && !tty) {
            throw CliException.usage("Refusing to approve without a TTY; pass --yes to confirm");
        }
        YouTubeApproval youTube = YouTubeApproval.of(madeForKids);
        UUID publicationId = PubCommand.parseId(id);
        ZoneId validatedZone = zone == null || zone.isBlank() ? null : PubCommand.parseZone(zone);
        String zoneId = validatedZone == null ? null : validatedZone.getId();
        PublicationScheduleRequest request = parseSchedule(at, zoneId);
        ZoneId displayZone = validatedZone == null ? ZoneOffset.UTC : validatedZone;
        Optional<PublicationResponse> confirmed = approve
                ? confirmApproval(session, console, youTube, publicationId, displayZone)
                : Optional.empty();
        if (approve && confirmed.isEmpty()) {
            Map<String, Object> aborted = new LinkedHashMap<>();
            aborted.put("scheduled", false);
            aborted.put("approved", false);
            session.output().print(aborted);
            return;
        }
        PublicationScheduleRequest body = withVersion(request,
                confirmed.map(PublicationResponse::version).orElse(null));
        PublicationResponse scheduled = session.api().call(session.settings(),
                (api, auth) -> api.schedulePublication(auth, publicationId, body));
        session.output().print(PubCommand.fields(scheduled, displayZone, options.table()));
    }

    private static PublicationScheduleRequest withVersion(PublicationScheduleRequest request, Long version) {
        return new PublicationScheduleRequest(request.scheduledAt(), request.localDateTime(), request.zone(),
                request.approve(), request.force(), version);
    }

    private Optional<PublicationResponse> confirmApproval(Session session, Console console, YouTubeApproval youTube,
            UUID publicationId,
            ZoneId zone) throws CliException {
        PublicationResponse preview = session.api().call(session.settings(),
                (api, auth) -> api.publication(auth, publicationId));
        System.err.println(preview.network()
                + "  " + preview.format()
                + currentApproval(preview, zone)
                + "  new time " + at.strip() + (this.zone == null || this.zone.isBlank() ? "" : " " + this.zone)
                + "  ai=" + (preview.aiGenerated() ? "yes" : "no")
                + YouTubeApproval.label(preview)
                + "  " + PubCommand.preview(preview));
        youTube.review(List.of(preview), console != null && console.isTerminal());
        if (yes) {
            return Optional.of(preview);
        }
        String answer = console.readLine("Schedule and approve this publication? [y/N]: ");
        if (answer == null) {
            return Optional.empty();
        }
        String normalized = answer.strip().toLowerCase(Locale.ROOT);
        return "y".equals(normalized) || "yes".equals(normalized) ? Optional.of(preview) : Optional.empty();
    }

    private static String currentApproval(PublicationResponse preview, ZoneId zone) {
        return "APPROVED".equals(preview.status())
                ? "  approved for " + PubCommand.formatIso(preview.scheduledAt(), zone)
                : "";
    }

    private PublicationScheduleRequest parseSchedule(String raw, String zone) throws CliException {
        if (raw == null || raw.isBlank()) {
            throw CliException.usage("--at is required");
        }
        String value = raw.strip();
        try {
            return new PublicationScheduleRequest(OffsetDateTime.parse(value), null, zone, approve, force, null);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return new PublicationScheduleRequest(Instant.parse(value).atOffset(ZoneOffset.UTC), null, zone,
                    approve, force, null);
        } catch (DateTimeParseException ignored) {
        }
        LocalDateTime local = parseLocal(value);
        if (local == null) {
            throw CliException.usage("Invalid timestamp for --at: " + raw);
        }
        return new PublicationScheduleRequest(null, local, zone, approve, force, null);
    }

    static LocalDateTime parseLocal(String value) {
        for (DateTimeFormatter formatter : new DateTimeFormatter[] {
                DateTimeFormatter.ISO_LOCAL_DATE_TIME,
                SPACE_LOCAL,
                SPACE_LOCAL_SECONDS }) {
            try {
                return LocalDateTime.parse(value, formatter);
            } catch (DateTimeParseException ignored) {
            }
        }
        return null;
    }
}
