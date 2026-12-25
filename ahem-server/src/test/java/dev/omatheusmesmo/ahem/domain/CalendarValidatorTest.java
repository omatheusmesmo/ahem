package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class CalendarValidatorTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    @Test
    void maxOnePublicationPerNetworkPerLocalDay() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        Instant day = ZonedDateTime.of(2027, 3, 10, 10, 0, 0, 0, SAO_PAULO).toInstant();
        Instant sameDay = ZonedDateTime.of(2027, 3, 10, 23, 30, 0, 0, SAO_PAULO).toInstant();
        List<CalendarScheduledPublication> pubs = List.of(
                scheduled(id1, PublicationFormat.X_THREAD, day),
                scheduled(id2, PublicationFormat.X_THREAD, sameDay));
        List<CalendarFinding> findings = CalendarValidator.validate(
                pubs, SAO_PAULO, Set.of(), LocalDate.of(2027, 3, 10), LocalDate.of(2027, 3, 10), defaultPolicy(),
                Instant.parse("2027-01-01T00:00:00Z"));
        assertTrue(findings.stream().anyMatch(f -> f.rule() == CalendarRule.MAX_PER_NETWORK_PER_DAY
                && f.severity() == FindingSeverity.ERROR
                && f.publicationIds().containsAll(List.of(id1, id2))));
    }

    @Test
    void localDayBoundaryDiffersFromUtcDay() {
        UUID id = UUID.randomUUID();
        Instant lateLocal = ZonedDateTime.of(2027, 6, 1, 23, 30, 0, 0, SAO_PAULO).toInstant();
        LocalDate local = lateLocal.atZone(SAO_PAULO).toLocalDate();
        assertEquals(LocalDate.of(2027, 6, 1), local);
        assertEquals(LocalDate.of(2027, 6, 2), lateLocal.atZone(ZoneId.of("UTC")).toLocalDate());
        List<CalendarFinding> findings = CalendarValidator.validate(
                List.of(scheduled(id, PublicationFormat.X_THREAD, lateLocal)),
                SAO_PAULO, Set.of(),
                local,
                local,
                defaultPolicy(),
                Instant.parse("2027-01-01T00:00:00Z"));
        assertTrue(findings.stream().noneMatch(f -> f.rule() == CalendarRule.SERIES_GAP));
    }

    @Test
    void honorsSeverityOverrideForFormatMix() {
        UUID linkedin = UUID.randomUUID();
        UUID instagram = UUID.randomUUID();
        Instant slot = ZonedDateTime.of(2027, 4, 1, 12, 0, 0, 0, SAO_PAULO).toInstant();
        List<CalendarScheduledPublication> pubs = List.of(
                scheduled(linkedin, PublicationFormat.LINKEDIN_DOCUMENT, slot),
                scheduled(instagram, PublicationFormat.INSTAGRAM_REEL, slot));
        Map<CalendarRule, FindingSeverity> severities = new EnumMap<>(CalendarRule.class);
        severities.put(CalendarRule.FORMAT_MIX, FindingSeverity.INFO);
        CalendarEvaluationPolicy policy = new CalendarEvaluationPolicy(
                Duration.ofMinutes(5),
                CalendarEvaluationPolicy.builtinDefaultSlots(),
                severities);
        List<CalendarFinding> findings = CalendarValidator.validate(
                pubs, SAO_PAULO, Set.of(), LocalDate.of(2027, 4, 1), LocalDate.of(2027, 4, 1), policy,
                Instant.parse("2027-01-01T00:00:00Z"));
        assertTrue(findings.stream().anyMatch(f -> f.rule() == CalendarRule.FORMAT_MIX
                && f.severity() == FindingSeverity.INFO));
    }

    @Test
    void rejectsYoutubeLongAndShortOnSameLocalDay() {
        UUID longVideo = UUID.randomUUID();
        UUID shortVideo = UUID.randomUUID();
        Instant day = ZonedDateTime.of(2027, 5, 1, 17, 0, 0, 0, SAO_PAULO).toInstant();
        List<CalendarFinding> findings = CalendarValidator.validate(
                List.of(
                        scheduled(longVideo, PublicationFormat.YOUTUBE_VIDEO, day),
                        scheduled(shortVideo, PublicationFormat.YOUTUBE_SHORT, day)),
                SAO_PAULO, Set.of(),
                LocalDate.of(2027, 5, 1),
                LocalDate.of(2027, 5, 1),
                defaultPolicy(),
                Instant.parse("2027-01-01T00:00:00Z"));
        assertTrue(findings.stream().anyMatch(f -> f.rule() == CalendarRule.YOUTUBE_LONG_AND_SHORT_SAME_DAY));
    }

    @Test
    void minLeadTimeUsesConfiguredDuration() {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2027-08-01T12:00:00Z");
        Instant tooSoon = now.plus(Duration.ofMinutes(2));
        List<CalendarFinding> findings = CalendarValidator.validate(
                List.of(scheduled(id, PublicationFormat.X_THREAD, tooSoon)),
                ZoneId.of("UTC"), Set.of(),
                LocalDate.of(2027, 8, 1),
                LocalDate.of(2027, 8, 1),
                defaultPolicy(),
                now);
        assertTrue(findings.stream().anyMatch(f -> f.rule() == CalendarRule.MIN_LEAD_TIME));
    }

    @Test
    void linkedInPostCountsAsAStaticDayInTheFormatMix() {
        Instant day = Instant.parse("2027-09-01T12:00:00Z");
        List<CalendarFinding> findings = CalendarValidator.validate(
                List.of(scheduled(UUID.randomUUID(), PublicationFormat.LINKEDIN_POST, day),
                        scheduled(UUID.randomUUID(), PublicationFormat.INSTAGRAM_REEL, day.plusSeconds(3600))),
                ZoneId.of("UTC"), Set.of(),
                LocalDate.of(2027, 9, 1),
                LocalDate.of(2027, 9, 1),
                defaultPolicy(),
                Instant.parse("2027-08-01T00:00:00Z"));

        assertTrue(findings.stream().anyMatch(f -> f.rule() == CalendarRule.FORMAT_MIX));
    }

    @Test
    void aQuietSundayIsJudgedInTheTimeZoneOfTheSeries() {
        UUID morning = UUID.randomUUID();
        UUID lateEvening = UUID.randomUUID();
        Instant lateSunday = ZonedDateTime.of(2027, 7, 4, 22, 30, 0, 0, SAO_PAULO).toInstant();
        assertEquals(LocalDate.of(2027, 7, 5), lateSunday.atZone(ZoneId.of("UTC")).toLocalDate());

        List<CalendarFinding> findings = quietSundays(
                scheduled(lateEvening, PublicationFormat.X_THREAD, lateSunday),
                scheduled(morning, PublicationFormat.LINKEDIN_POST,
                        ZonedDateTime.of(2027, 7, 4, 9, 0, 0, 0, SAO_PAULO).toInstant()),
                scheduled(UUID.randomUUID(), PublicationFormat.X_THREAD,
                        ZonedDateTime.of(2027, 7, 3, 22, 30, 0, 0, SAO_PAULO).toInstant()));

        List<CalendarFinding> quiet = findings.stream().filter(f -> f.rule() == CalendarRule.QUIET_WEEKDAY).toList();
        assertEquals(1, quiet.size());
        assertEquals(FindingSeverity.ERROR, quiet.getFirst().severity());
        assertEquals(LocalDate.of(2027, 7, 4), quiet.getFirst().date());
        assertEquals(Set.of(lateEvening, morning), Set.copyOf(quiet.getFirst().publicationIds()));
        assertTrue(quiet.getFirst().message().contains(lateEvening.toString()));
    }

    @Test
    void aQuietDayWithNothingOnItIsNotAGap() {
        List<CalendarFinding> findings = quietSundays(
                scheduled(UUID.randomUUID(), PublicationFormat.X_THREAD,
                        ZonedDateTime.of(2027, 7, 3, 10, 0, 0, 0, SAO_PAULO).toInstant()));

        assertEquals(List.of(LocalDate.of(2027, 7, 5)), findings.stream()
                .filter(f -> f.rule() == CalendarRule.SERIES_GAP)
                .map(CalendarFinding::date)
                .toList());
        assertTrue(findings.stream().noneMatch(f -> f.rule() == CalendarRule.QUIET_WEEKDAY));
    }

    private static List<CalendarFinding> quietSundays(CalendarScheduledPublication... publications) {
        return CalendarValidator.validate(List.of(publications), SAO_PAULO, Set.of(DayOfWeek.SUNDAY),
                LocalDate.of(2027, 7, 3), LocalDate.of(2027, 7, 5), defaultPolicy(),
                Instant.parse("2027-01-01T00:00:00Z"));
    }

    private static CalendarScheduledPublication scheduled(UUID id, PublicationFormat format, Instant at) {
        return new CalendarScheduledPublication(id, UUID.randomUUID(), format, PublicationStatus.SCHEDULED, at);
    }

    private static CalendarEvaluationPolicy defaultPolicy() {
        Map<CalendarRule, FindingSeverity> severities = new EnumMap<>(CalendarRule.class);
        for (CalendarRule rule : CalendarRule.values()) {
            severities.put(rule, rule == CalendarRule.FORMAT_MIX || rule == CalendarRule.FORMAT_REPEAT
                    ? FindingSeverity.WARNING
                    : rule == CalendarRule.SERIES_GAP ? FindingSeverity.INFO : FindingSeverity.ERROR);
        }
        return new CalendarEvaluationPolicy(Duration.ofMinutes(5), CalendarEvaluationPolicy.builtinDefaultSlots(), severities);
    }
}
