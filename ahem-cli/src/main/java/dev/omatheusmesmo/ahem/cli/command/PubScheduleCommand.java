package dev.omatheusmesmo.ahem.cli.command;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "schedule", description = "Schedule a draft or scheduled publication")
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

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        UUID publicationId = PubCommand.parseId(id);
        ZoneId validatedZone = zone == null || zone.isBlank() ? null : PubCommand.parseZone(zone);
        String zoneId = validatedZone == null ? null : validatedZone.getId();
        PublicationScheduleRequest request = parseSchedule(at, zoneId);
        PublicationResponse scheduled = session.api().call(session.settings(),
                (api, auth) -> api.schedulePublication(auth, publicationId, request));
        ZoneId displayZone = validatedZone == null ? ZoneOffset.UTC : validatedZone;
        session.output().print(PubCommand.fields(scheduled, displayZone, options.table()));
    }

    private static PublicationScheduleRequest parseSchedule(String raw, String zone) throws CliException {
        if (raw == null || raw.isBlank()) {
            throw CliException.usage("--at is required");
        }
        String value = raw.strip();
        try {
            return new PublicationScheduleRequest(OffsetDateTime.parse(value), null, zone);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return new PublicationScheduleRequest(Instant.parse(value).atOffset(ZoneOffset.UTC), null, zone);
        } catch (DateTimeParseException ignored) {
        }
        LocalDateTime local = parseLocal(value);
        if (local == null) {
            throw CliException.usage("Invalid timestamp for --at: " + raw);
        }
        return new PublicationScheduleRequest(null, local, zone);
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
