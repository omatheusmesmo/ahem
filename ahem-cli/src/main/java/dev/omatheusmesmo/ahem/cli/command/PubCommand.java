package dev.omatheusmesmo.ahem.cli.command;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.aesh.command.CommandDefinition;

import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationStepResponse;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "pub", description = "Create, schedule, approve and manage publications", groupCommands = {
        PubListCommand.class, PubGetCommand.class, PubCreateCommand.class, PubSetCommand.class,
        PubScheduleCommand.class, PubApproveCommand.class, PubUnapproveCommand.class, PubCancelCommand.class,
        PubRetryCommand.class, PubPublishNowCommand.class })
public class PubCommand extends GroupCommand {

    private static final DateTimeFormatter TABLE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z");

    static UUID parseId(String value) throws CliException {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw CliException.usage("Invalid publication id: " + value);
        }
    }

    static ZoneId resolveSeriesZone(Session session, String seriesSlug) throws CliException {
        if (seriesSlug == null || seriesSlug.isBlank()) {
            return ZoneOffset.UTC;
        }
        SeriesResponse series = session.api().call(session.settings(),
                (api, auth) -> api.series(auth, seriesSlug.strip()));
        return parseZone(series.timezone());
    }

    static ZoneId parseZone(String zone) throws CliException {
        if (zone == null || zone.isBlank()) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(zone.strip());
        } catch (RuntimeException e) {
            throw CliException.usage("Invalid time zone: " + zone);
        }
    }

    static String formatIso(Instant instant, ZoneId zone) {
        if (instant == null) {
            return null;
        }
        ZoneId effective = zone == null ? ZoneOffset.UTC : zone;
        return instant.atZone(effective).toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    static String formatTableTime(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "-";
        }
        ZoneId effective = zone == null ? ZoneOffset.UTC : zone;
        return TABLE_TIME.format(instant.atZone(effective));
    }

    static OffsetDateTime parseFilterTimestamp(String raw, String flag, ZoneId zone, boolean endOfDay)
            throws CliException {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return Instant.parse(value).atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
        }
        try {
            LocalDate date = LocalDate.parse(value);
            ZoneId effective = zone == null ? ZoneOffset.UTC : zone;
            LocalDateTime local = endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
            return local.atZone(effective).toOffsetDateTime();
        } catch (DateTimeParseException e) {
            throw CliException.usage("Invalid timestamp for " + flag + ": " + raw);
        }
    }

    static Map<String, Object> fields(PublicationResponse publication, ZoneId zone, boolean table) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", publication.id().toString());
        out.put("postId", publication.postId() == null ? null : publication.postId().toString());
        out.put("accountId", publication.accountId() == null ? null : publication.accountId().toString());
        out.put("network", publication.network());
        out.put("format", publication.format());
        out.put("status", publication.status());
        out.put("scheduledAt", formatTime(publication.scheduledAt(), zone, table));
        out.put("approvedAt", formatTime(publication.approvedAt(), zone, table));
        out.put("publishedAt", formatTime(publication.publishedAt(), zone, table));
        out.put("externalId", publication.externalId());
        out.put("permalink", publication.permalink());
        out.put("failureReason", publication.failureReason());
        out.put("aiGenerated", table ? (publication.aiGenerated() ? "yes" : "no") : publication.aiGenerated());
        if (YouTubeApproval.isYouTube(publication)) {
            out.put("madeForKids",
                    table ? YouTubeApproval.value(publication.madeForKids()) : publication.madeForKids());
        }
        out.put("estimatedCostUsd",
                publication.estimatedCostUsd() == null ? null : publication.estimatedCostUsd().toPlainString());
        out.put("version", publication.version());
        out.put("createdAt", formatTime(publication.createdAt(), zone, table));
        out.put("updatedAt", formatTime(publication.updatedAt(), zone, table));
        if (!table) {
            out.put("items", items(publication.items()));
            out.put("steps", steps(publication.steps(), zone));
            out.put("allowedActions", publication.allowedActions() == null ? List.of() : publication.allowedActions());
        } else {
            out.put("allowedActions",
                    publication.allowedActions() == null ? "" : String.join(",", publication.allowedActions()));
        }
        return out;
    }

    static Map<String, Object> reviewFields(PublicationResponse publication, ZoneId zone) {
        Map<String, Object> out = fields(publication, zone, true);
        List<PublicationItemResponse> items = publication.items() == null ? List.of() : publication.items();
        for (PublicationItemResponse item : items) {
            String prefix = "item " + item.position() + " ";
            out.put(prefix + "title", item.title());
            out.put(prefix + "text", item.text());
            out.put(prefix + "altText", item.altText());
            out.put(prefix + "media", item.media() == null ? ""
                    : item.media().stream()
                            .map(PubCommand::mediaLine)
                            .collect(Collectors.joining("; ")));
        }
        return out;
    }

    private static String mediaLine(PublicationMediaResponse media) {
        String line = media.role() + " " + media.mediaAssetId();
        return media.altText() == null ? line : line + " (" + media.altText() + ")";
    }

    static Map<String, Object> summaryRow(PublicationResponse publication, ZoneId zone, boolean table) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", publication.id().toString());
        out.put("network", publication.network());
        out.put("format", publication.format());
        out.put("status", publication.status());
        out.put("scheduledAt", formatTime(publication.scheduledAt(), zone, table));
        out.put("aiGenerated", table ? (publication.aiGenerated() ? "yes" : "no") : publication.aiGenerated());
        out.put("permalink", table && publication.permalink() == null ? "-" : publication.permalink());
        return out;
    }

    static String preview(PublicationResponse publication) {
        if (publication.items() == null || publication.items().isEmpty()) {
            return "";
        }
        String text = publication.items().getFirst().text();
        if (text == null) {
            return "";
        }
        String collapsed = text.replaceAll("\\s+", " ").strip();
        if (collapsed.length() <= 80) {
            return collapsed;
        }
        return collapsed.substring(0, 77) + "...";
    }

    private static String formatTime(Instant instant, ZoneId zone, boolean table) {
        return table ? formatTableTime(instant, zone) : formatIso(instant, zone);
    }

    private static List<Map<String, Object>> items(List<PublicationItemResponse> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream().map(PubCommand::itemFields).toList();
    }

    private static Map<String, Object> itemFields(PublicationItemResponse item) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", item.id() == null ? null : item.id().toString());
        out.put("position", item.position());
        out.put("title", item.title());
        out.put("text", item.text());
        out.put("altText", item.altText());
        out.put("media", item.media() == null ? List.of() : item.media().stream().map(PubCommand::mediaFields).toList());
        return out;
    }

    private static Map<String, Object> mediaFields(PublicationMediaResponse media) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mediaAssetId", media.mediaAssetId() == null ? null : media.mediaAssetId().toString());
        out.put("position", media.position());
        out.put("role", media.role());
        out.put("altText", media.altText());
        return out;
    }

    private static List<Map<String, Object>> steps(List<PublicationStepResponse> steps, ZoneId zone) {
        if (steps == null) {
            return List.of();
        }
        return steps.stream().map(step -> stepFields(step, zone)).toList();
    }

    private static Map<String, Object> stepFields(PublicationStepResponse step, ZoneId zone) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", step.id() == null ? null : step.id().toString());
        out.put("position", step.position());
        out.put("action", step.action());
        out.put("status", step.status());
        out.put("externalRef", step.externalRef());
        out.put("attempts", step.attempts());
        out.put("waitCount", step.waitCount());
        out.put("nextAttemptAt", formatIso(step.nextAttemptAt(), zone));
        out.put("lastError", step.lastError());
        out.put("updatedAt", formatIso(step.updatedAt(), zone));
        return out;
    }
}
