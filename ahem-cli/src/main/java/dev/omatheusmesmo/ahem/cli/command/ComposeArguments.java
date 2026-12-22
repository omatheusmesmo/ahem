package dev.omatheusmesmo.ahem.cli.command;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.api.CompositionOverride;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

/**
 * The content flags of {@code post compose}, turned into a request. Everything is checked before the
 * first file is uploaded.
 */
record ComposeArguments(
        String title,
        String text,
        String textFile,
        List<String> media,
        List<String> targets,
        List<String> overrides,
        String schedule,
        boolean aiGenerated) {

    private static final List<String> OVERRIDE_FIELDS = List.of("title", "text", "media", "format", "schedule",
            "single", "made-for-kids");

    boolean given() {
        return title != null || text != null || textFile != null || !media.isEmpty() || !targets.isEmpty()
                || !overrides.isEmpty() || schedule != null || aiGenerated;
    }

    CompositionRequest toRequest(Session session, String series) throws CliException {
        if (text != null && textFile != null) {
            throw CliException.usage("Pass --text or --text-file, not both");
        }
        if (text == null && textFile == null) {
            throw CliException.usage(
                    "Composing replaces the stored composition: pass --text or --text-file (or --file)");
        }
        if (targets.isEmpty()) {
            throw CliException.usage("Pass --to <network>[:<account>] for each network");
        }
        String body = text != null ? text : read(textFile, "--text-file");
        List<MediaSource> baseMedia = sources(media);
        Map<String, Map<String, String>> byNetwork = parseOverrides();

        AccountDirectory directory = AccountDirectory.load(session.api(), session.settings());
        List<AccountResponse> accounts = new ArrayList<>();
        for (String target : targets) {
            accounts.add(directory.resolve(target));
        }
        for (String network : byNetwork.keySet()) {
            if (accounts.stream().noneMatch(account -> account.network().equalsIgnoreCase(network))) {
                throw CliException.usage("--override " + network + ".* has no matching --to " + network);
            }
        }

        ZoneId zone = needsZone(byNetwork) ? PubCommand.resolveSeriesZone(session, series) : null;
        OffsetDateTime scheduledAt = schedule == null ? null : timestamp(schedule, "--schedule", zone);
        List<PendingTarget> pending = new ArrayList<>();
        for (AccountResponse account : accounts) {
            pending.add(pending(account, byNetwork, scheduledAt, zone));
        }

        Map<Path, UUID> uploaded = new LinkedHashMap<>();
        List<UUID> baseIds = upload(session, baseMedia, uploaded);
        List<CompositionTargetRequest> requests = new ArrayList<>();
        for (PendingTarget target : pending) {
            List<UUID> mediaIds = target.media() == null ? null : upload(session, target.media(), uploaded);
            CompositionOverride override = target.title() == null && target.text() == null && mediaIds == null
                    ? null
                    : new CompositionOverride(target.title(), target.text(), mediaIds, null);
            requests.add(new CompositionTargetRequest(target.accountId(), target.format(), target.scheduledAt(),
                    target.single(), target.madeForKids(), override));
        }
        return new CompositionRequest(title, body, aiGenerated, baseIds, requests);
    }

    private PendingTarget pending(AccountResponse account, Map<String, Map<String, String>> byNetwork,
            OffsetDateTime scheduledAt, ZoneId zone) throws CliException {
        Map<String, String> fields = byNetwork.getOrDefault(account.network().toLowerCase(Locale.ROOT), Map.of());
        String flag = "--override " + account.network().toLowerCase(Locale.ROOT) + ".";
        String overriddenTitle = value(fields.get("title"), flag + "title");
        String overriddenText = value(fields.get("text"), flag + "text");
        String overriddenMedia = fields.get("media");
        String format = fields.get("format");
        String overriddenSchedule = fields.get("schedule");
        return new PendingTarget(
                account.id(),
                format == null ? null : format.strip().toUpperCase(Locale.ROOT),
                overriddenSchedule == null ? scheduledAt
                        : timestamp(overriddenSchedule, flag + "schedule", zone),
                flag(fields.get("single"), flag + "single"),
                flag(fields.get("made-for-kids"), flag + "made-for-kids"),
                overriddenTitle == null ? null : overriddenTitle.strip(),
                overriddenText,
                overriddenMedia == null ? null : sources(split(overriddenMedia)));
    }

    private Map<String, Map<String, String>> parseOverrides() throws CliException {
        Map<String, Map<String, String>> byNetwork = new LinkedHashMap<>();
        for (String override : overrides) {
            int equals = override.indexOf('=');
            int dot = override.indexOf('.');
            if (dot <= 0 || equals < 0 || dot > equals) {
                throw CliException.usage("--override takes <network>.<field>=<value or @file>, got " + override);
            }
            String network = override.substring(0, dot).strip().toLowerCase(Locale.ROOT);
            String field = override.substring(dot + 1, equals).strip().toLowerCase(Locale.ROOT);
            if (!OVERRIDE_FIELDS.contains(field)) {
                throw CliException.usage("Unknown --override field " + field + ". Fields: "
                        + String.join(", ", OVERRIDE_FIELDS));
            }
            String previous = byNetwork.computeIfAbsent(network, key -> new LinkedHashMap<>())
                    .put(field, override.substring(equals + 1));
            if (previous != null) {
                throw CliException.usage("--override " + network + "." + field + " is given twice");
            }
        }
        return byNetwork;
    }

    private boolean needsZone(Map<String, Map<String, String>> byNetwork) {
        return schedule != null || byNetwork.values().stream().anyMatch(fields -> fields.containsKey("schedule"));
    }

    private static OffsetDateTime timestamp(String raw, String flag, ZoneId zone) throws CliException {
        String value = raw.strip();
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException notAnOffsetTimestamp) {
            LocalDateTime local = PubScheduleCommand.parseLocal(value);
            if (local == null) {
                throw CliException.usage("Invalid timestamp for " + flag + ": " + raw);
            }
            return local.atZone(zone).toOffsetDateTime();
        }
    }

    private static Boolean flag(String raw, String name) throws CliException {
        if (raw == null) {
            return null;
        }
        String value = raw.strip().toLowerCase(Locale.ROOT);
        if (value.equals("true") || value.equals("false")) {
            return Boolean.valueOf(value);
        }
        throw CliException.usage(name + " takes true or false");
    }

    /** A value starting with {@code @} names a file, and {@code @@} stands for a literal {@code @}. */
    private static String value(String raw, String flag) throws CliException {
        if (raw == null || !raw.startsWith("@")) {
            return raw;
        }
        return raw.startsWith("@@") ? raw.substring(1) : read(raw.substring(1), flag);
    }

    private static List<String> split(String list) {
        return list.isBlank() ? List.of()
                : List.of(list.split(",")).stream().map(String::strip).collect(Collectors.toList());
    }

    private static List<MediaSource> sources(List<String> values) throws CliException {
        List<MediaSource> sources = new ArrayList<>();
        for (String value : values) {
            sources.add(source(value));
        }
        return sources;
    }

    private static MediaSource source(String value) throws CliException {
        try {
            return new MediaSource(UUID.fromString(value), null);
        } catch (IllegalArgumentException notAnAssetId) {
            Path path = path(value);
            if (!Files.isRegularFile(path)) {
                throw CliException.usage("Media is neither an asset id nor a file: " + value);
            }
            return new MediaSource(null, path);
        }
    }

    private static List<UUID> upload(Session session, List<MediaSource> sources, Map<Path, UUID> uploaded)
            throws CliException {
        List<UUID> ids = new ArrayList<>();
        for (MediaSource source : sources) {
            UUID id = source.id() != null ? source.id() : uploaded.get(source.file());
            if (id == null) {
                MediaAssetResponse asset = session.api().call(session.settings(),
                        (api, auth) -> api.upload(auth, source.file().toFile()));
                id = asset.id();
                uploaded.put(source.file(), id);
            }
            ids.add(id);
        }
        return ids;
    }

    static String read(String file, String flag) throws CliException {
        Path path = path(file);
        if (!Files.isRegularFile(path)) {
            throw CliException.usage(flag + " is not a regular file: " + file);
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw CliException.usage("Cannot read " + file + ": " + e.getMessage());
        }
    }

    private static Path path(String file) throws CliException {
        try {
            return Path.of(file);
        } catch (InvalidPathException e) {
            throw CliException.usage("Invalid file path: " + file);
        }
    }

    private record MediaSource(UUID id, Path file) {
    }

    private record PendingTarget(UUID accountId, String format, OffsetDateTime scheduledAt, Boolean single,
            Boolean madeForKids, String title, String text, List<MediaSource> media) {
    }
}
