package dev.omatheusmesmo.ahem.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public final class CalendarValidator {

    public static final int MAX_PUBLICATIONS_PER_NETWORK_PER_DAY = 1;

    private CalendarValidator() {
    }

    public static List<CalendarFinding> validate(
            List<CalendarScheduledPublication> publications,
            ZoneId zone,
            Set<DayOfWeek> quietWeekdays,
            LocalDate rangeStart,
            LocalDate rangeEnd,
            CalendarEvaluationPolicy policy,
            Instant now) {
        List<CalendarScheduledPublication> active = publications.stream()
                .filter(p -> p.status() != PublicationStatus.CANCELLED && p.scheduledAt() != null)
                .toList();

        List<CalendarFinding> findings = new ArrayList<>();
        emitIfEnabled(findings, policy, CalendarRule.MIN_LEAD_TIME, () -> checkMinLeadTime(active, zone, policy, now));
        emitIfEnabled(findings, policy, CalendarRule.MAX_PER_NETWORK_PER_DAY,
                () -> checkMaxPerNetworkPerDay(active, zone, policy));
        emitIfEnabled(findings, policy, CalendarRule.FORMAT_MIX, () -> checkFormatMix(active, zone, policy));
        emitIfEnabled(findings, policy, CalendarRule.FORMAT_REPEAT, () -> checkFormatRepeat(active, zone, policy));
        emitIfEnabled(findings, policy, CalendarRule.YOUTUBE_LONG_AND_SHORT_SAME_DAY,
                () -> checkYoutubeLongAndShort(active, zone, policy));
        emitIfEnabled(findings, policy, CalendarRule.QUIET_WEEKDAY,
                () -> checkQuietWeekdays(active, zone, quietWeekdays));
        if (rangeStart != null && rangeEnd != null && !rangeEnd.isBefore(rangeStart)) {
            emitIfEnabled(findings, policy, CalendarRule.SERIES_GAP,
                    () -> checkSeriesGaps(active, zone, quietWeekdays, rangeStart, rangeEnd));
        }
        return List.copyOf(findings);
    }

    private static void emitIfEnabled(
            List<CalendarFinding> findings,
            CalendarEvaluationPolicy policy,
            CalendarRule rule,
            Supplier<List<CalendarFinding>> checker) {
        FindingSeverity severity = policy.severityFor(rule);
        if (severity == null) {
            return;
        }
        for (CalendarFinding raw : checker.get()) {
            findings.add(new CalendarFinding(raw.rule(), severity, raw.date(), raw.publicationIds(), raw.message()));
        }
    }

    private static List<CalendarFinding> checkMinLeadTime(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            CalendarEvaluationPolicy policy,
            Instant now) {
        Instant deadline = now.plus(policy.minLeadTime());
        List<CalendarFinding> findings = new ArrayList<>();
        for (CalendarScheduledPublication pub : active) {
            if (pub.scheduledAt().isBefore(deadline)) {
                LocalDate day = localDate(pub, zone);
                findings.add(new CalendarFinding(
                        CalendarRule.MIN_LEAD_TIME,
                        FindingSeverity.ERROR,
                        day,
                        List.of(pub.id()),
                        "Publication " + pub.id() + " is scheduled before the minimum lead time of "
                                + policy.minLeadTime().toSeconds() + " seconds"));
            }
        }
        return findings;
    }

    private static List<CalendarFinding> checkMaxPerNetworkPerDay(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            CalendarEvaluationPolicy policy) {
        Map<LocalDate, Map<Network, List<UUID>>> byDay = new HashMap<>();
        for (CalendarScheduledPublication pub : active) {
            LocalDate day = localDate(pub, zone);
            byDay.computeIfAbsent(day, ignored -> new EnumMap<>(Network.class))
                    .computeIfAbsent(pub.network(), ignored -> new ArrayList<>())
                    .add(pub.id());
        }
        List<CalendarFinding> findings = new ArrayList<>();
        for (var dayEntry : byDay.entrySet()) {
            for (var networkEntry : dayEntry.getValue().entrySet()) {
                List<UUID> ids = networkEntry.getValue();
                if (ids.size() > MAX_PUBLICATIONS_PER_NETWORK_PER_DAY) {
                    findings.add(new CalendarFinding(
                            CalendarRule.MAX_PER_NETWORK_PER_DAY,
                            FindingSeverity.ERROR,
                            dayEntry.getKey(),
                            List.copyOf(ids),
                            "At most one " + networkEntry.getKey() + " publication per local day on " + dayEntry.getKey()
                                    + ", found " + ids.size() + ": " + formatIds(ids)));
                }
            }
        }
        return findings;
    }

    private static List<CalendarFinding> checkFormatMix(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            CalendarEvaluationPolicy policy) {
        Map<LocalDate, List<CalendarScheduledPublication>> byDay = groupByDay(active, zone);
        List<CalendarFinding> findings = new ArrayList<>();
        for (var entry : byDay.entrySet()) {
            Set<PublicationFormat> formats = entry.getValue().stream()
                    .map(CalendarScheduledPublication::format)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            boolean carouselDay = formats.contains(PublicationFormat.LINKEDIN_DOCUMENT)
                    || formats.contains(PublicationFormat.LINKEDIN_POST)
                    || formats.contains(PublicationFormat.INSTAGRAM_CAROUSEL)
                    || formats.contains(PublicationFormat.INSTAGRAM_IMAGE);
            boolean videoDay = formats.contains(PublicationFormat.LINKEDIN_VIDEO)
                    || formats.contains(PublicationFormat.INSTAGRAM_REEL);
            boolean mixed = (formats.contains(PublicationFormat.LINKEDIN_DOCUMENT)
                    && formats.contains(PublicationFormat.INSTAGRAM_REEL))
                    || (formats.contains(PublicationFormat.LINKEDIN_VIDEO)
                            && formats.contains(PublicationFormat.INSTAGRAM_CAROUSEL))
                    || (formats.contains(PublicationFormat.LINKEDIN_DOCUMENT)
                            && formats.contains(PublicationFormat.LINKEDIN_VIDEO))
                    || (formats.contains(PublicationFormat.INSTAGRAM_CAROUSEL)
                            && formats.contains(PublicationFormat.INSTAGRAM_REEL));
            if (mixed || (carouselDay && videoDay)) {
                List<UUID> ids = entry.getValue().stream().map(CalendarScheduledPublication::id).toList();
                findings.add(new CalendarFinding(
                        CalendarRule.FORMAT_MIX,
                        FindingSeverity.WARNING,
                        entry.getKey(),
                        ids,
                        "LinkedIn and Instagram formats mix on " + entry.getKey()
                                + " (expected carousel day or video day): " + formatIds(ids)));
            }
        }
        return findings;
    }

    private static List<CalendarFinding> checkFormatRepeat(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            CalendarEvaluationPolicy policy) {
        Map<LocalDate, DayKind> dayKinds = new HashMap<>();
        for (var entry : groupByDay(active, zone).entrySet()) {
            DayKind kind = classifyDay(entry.getValue());
            if (kind != null) {
                dayKinds.put(entry.getKey(), kind);
            }
        }
        List<LocalDate> sorted = dayKinds.keySet().stream().sorted().toList();
        List<CalendarFinding> findings = new ArrayList<>();
        for (int i = 1; i < sorted.size(); i++) {
            LocalDate prev = sorted.get(i - 1);
            LocalDate cur = sorted.get(i);
            if (ChronoUnit.DAYS.between(prev, cur) == 1
                    && dayKinds.get(prev) == dayKinds.get(cur)) {
                findings.add(new CalendarFinding(
                        CalendarRule.FORMAT_REPEAT,
                        FindingSeverity.WARNING,
                        cur,
                        List.of(),
                        "Consecutive " + dayKinds.get(cur).label() + " days on " + prev + " and " + cur));
            }
        }
        return findings;
    }

    private static List<CalendarFinding> checkYoutubeLongAndShort(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            CalendarEvaluationPolicy policy) {
        Map<LocalDate, List<CalendarScheduledPublication>> byDay = groupByDay(active, zone);
        List<CalendarFinding> findings = new ArrayList<>();
        for (var entry : byDay.entrySet()) {
            boolean hasLong = entry.getValue().stream()
                    .anyMatch(p -> p.format() == PublicationFormat.YOUTUBE_VIDEO);
            boolean hasShort = entry.getValue().stream()
                    .anyMatch(p -> p.format() == PublicationFormat.YOUTUBE_SHORT);
            if (hasLong && hasShort) {
                List<UUID> ids = entry.getValue().stream()
                        .filter(p -> p.format() == PublicationFormat.YOUTUBE_VIDEO
                                || p.format() == PublicationFormat.YOUTUBE_SHORT)
                        .map(CalendarScheduledPublication::id)
                        .toList();
                findings.add(new CalendarFinding(
                        CalendarRule.YOUTUBE_LONG_AND_SHORT_SAME_DAY,
                        FindingSeverity.ERROR,
                        entry.getKey(),
                        ids,
                        "YOUTUBE_VIDEO and YOUTUBE_SHORT must not share local day " + entry.getKey() + ": "
                                + formatIds(ids)));
            }
        }
        return findings;
    }

    private static List<CalendarFinding> checkQuietWeekdays(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            Set<DayOfWeek> quietWeekdays) {
        List<CalendarFinding> findings = new ArrayList<>();
        for (var entry : new TreeMap<>(groupByDay(active, zone)).entrySet()) {
            DayOfWeek weekday = entry.getKey().getDayOfWeek();
            if (quietWeekdays.contains(weekday)) {
                List<UUID> ids = entry.getValue().stream().map(CalendarScheduledPublication::id).toList();
                findings.add(new CalendarFinding(
                        CalendarRule.QUIET_WEEKDAY,
                        FindingSeverity.ERROR,
                        entry.getKey(),
                        ids,
                        weekday + " is a quiet day of this series, scheduled on " + entry.getKey() + ": "
                                + formatIds(ids)));
            }
        }
        return findings;
    }

    private static List<CalendarFinding> checkSeriesGaps(
            List<CalendarScheduledPublication> active,
            ZoneId zone,
            Set<DayOfWeek> quietWeekdays,
            LocalDate rangeStart,
            LocalDate rangeEnd) {
        Set<LocalDate> scheduledDays = active.stream()
                .map(p -> localDate(p, zone))
                .collect(Collectors.toSet());
        List<CalendarFinding> findings = new ArrayList<>();
        for (LocalDate day = rangeStart; !day.isAfter(rangeEnd); day = day.plusDays(1)) {
            if (!scheduledDays.contains(day) && !quietWeekdays.contains(day.getDayOfWeek())) {
                findings.add(new CalendarFinding(
                        CalendarRule.SERIES_GAP,
                        FindingSeverity.INFO,
                        day,
                        List.of(),
                        "No publication scheduled on " + day));
            }
        }
        return findings;
    }

    private static Map<LocalDate, List<CalendarScheduledPublication>> groupByDay(
            List<CalendarScheduledPublication> active,
            ZoneId zone) {
        Map<LocalDate, List<CalendarScheduledPublication>> grouped = new HashMap<>();
        for (CalendarScheduledPublication pub : active) {
            LocalDate day = localDate(pub, zone);
            grouped.computeIfAbsent(day, ignored -> new ArrayList<>()).add(pub);
        }
        return grouped;
    }

    private static LocalDate localDate(CalendarScheduledPublication pub, ZoneId zone) {
        ZoneId effective = zone != null ? zone : ZoneId.of("UTC");
        return pub.scheduledAt().atZone(effective).toLocalDate();
    }

    private static DayKind classifyDay(List<CalendarScheduledPublication> pubs) {
        boolean carousel = pubs.stream().anyMatch(p -> p.format() == PublicationFormat.LINKEDIN_DOCUMENT
                || p.format() == PublicationFormat.LINKEDIN_POST
                || p.format() == PublicationFormat.INSTAGRAM_CAROUSEL
                || p.format() == PublicationFormat.INSTAGRAM_IMAGE);
        boolean video = pubs.stream().anyMatch(p -> p.format() == PublicationFormat.LINKEDIN_VIDEO
                || p.format() == PublicationFormat.INSTAGRAM_REEL);
        if (carousel && !video) {
            return DayKind.CAROUSEL;
        }
        if (video && !carousel) {
            return DayKind.VIDEO;
        }
        return null;
    }

    private static String formatIds(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(", "));
    }

    private enum DayKind {
        CAROUSEL("carousel"),
        VIDEO("video");

        private final String label;

        DayKind(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }
}
