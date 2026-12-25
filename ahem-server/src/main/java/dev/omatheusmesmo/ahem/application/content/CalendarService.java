package dev.omatheusmesmo.ahem.application.content;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.CalendarEvaluationPolicy;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.domain.CalendarScheduledPublication;
import dev.omatheusmesmo.ahem.domain.CalendarValidator;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class CalendarService {

    private final SeriesRepository seriesRepository;
    private final PostRepository posts;
    private final PublicationRepository publications;
    private final CalendarPolicyMapper policyMapper;
    private final Clock clock;

    CalendarService(SeriesRepository seriesRepository, PostRepository posts, PublicationRepository publications,
            CalendarPolicyMapper policyMapper, Clock clock) {
        this.seriesRepository = seriesRepository;
        this.posts = posts;
        this.publications = publications;
        this.policyMapper = policyMapper;
        this.clock = clock;
    }

    public CalendarView calendar(UUID ownerId, String seriesSlug, LocalDate from, LocalDate to) {
        SeriesContext context = loadSeriesContext(ownerId, seriesSlug, from, to);
        List<CalendarFinding> findings = validate(context);
        Map<LocalDate, List<UUID>> days = groupByLocalDay(context);
        return new CalendarView(days, findings);
    }

    public List<CalendarFinding> validate(UUID ownerId, String seriesSlug, LocalDate from, LocalDate to) {
        return validate(loadSeriesContext(ownerId, seriesSlug, from, to));
    }

    @Transactional
    public int applyDefaultSlots(UUID ownerId, String seriesSlug, LocalDate startDate) {
        Series series = seriesRepository.findBySlug(ownerId, seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));
        List<Post> ordered = posts.listAllBySeries(ownerId, series.id());
        CalendarEvaluationPolicy policy = policyMapper.evaluationPolicy();
        ZoneId zone = series.timezone();
        Instant now = clock.instant();
        int updated = 0;
        for (Post post : ordered) {
            LocalDate day = startDate.plusDays(post.ordinal() - 1L);
            List<Publication> drafts = publications.findByPost(ownerId, post.id(), PageRequest.first(100))
                    .stream()
                    .filter(p -> p.status() == PublicationStatus.DRAFT && p.scheduledAt() == null)
                    .toList();
            for (Publication draft : drafts) {
                LocalDate slotDay = day;
                ZonedDateTime zoned = ZonedDateTime.of(slotDay, slotTime(draft.format(), policy), zone);
                Publication scheduled = draft.scheduledFor(zoned.toInstant(), now)
                        .transitionTo(PublicationStatus.SCHEDULED, now);
                publications.save(scheduled.customizedByOwner());
                updated++;
            }
        }
        return updated;
    }

    public void assertApprovable(Publication publication, boolean force) {
        if (force || publication.postId() == null) {
            return;
        }
        String seriesSlug = seriesSlugForPost(publication.ownerId(), publication.postId());
        if (seriesSlug == null) {
            return;
        }
        List<CalendarFinding> blocking = errorsInvolvingPublication(publication.ownerId(), seriesSlug, publication.id());
        if (!blocking.isEmpty()) {
            throw new CalendarViolationException(blocking.getFirst().message(), blocking);
        }
    }

    public void assertSeriesBulkApprovable(UUID ownerId, String seriesSlug, List<UUID> publicationIds, boolean force) {
        if (force) {
            return;
        }
        List<CalendarFinding> all = validate(ownerId, seriesSlug, null, null);
        for (UUID id : publicationIds) {
            List<CalendarFinding> blocking = all.stream()
                    .filter(f -> f.severity() == FindingSeverity.ERROR && f.publicationIds().contains(id))
                    .toList();
            if (!blocking.isEmpty()) {
                throw new CalendarViolationException(blocking.getFirst().message(), blocking);
            }
        }
    }

    /**
     * The findings that involve the moved publications, on the series as it would be with their new times. Gaps are
     * not checked, because they involve no publication.
     */
    public List<CalendarFinding> findingsAfter(UUID ownerId, Series series, Map<UUID, Instant> newTimes) {
        List<CalendarScheduledPublication> scheduled = publications
                .findScheduledBySeries(ownerId, series.slug(), null, null)
                .stream()
                .map(p -> toScheduled(p, newTimes.getOrDefault(p.id(), p.scheduledAt())))
                .toList();
        return validate(new SeriesContext(series.timezone(), series.quietWeekdays(), null, null, scheduled)).stream()
                .filter(f -> f.publicationIds().stream().anyMatch(newTimes::containsKey))
                .toList();
    }

    public static CalendarFindingResponse response(CalendarFinding finding) {
        return new CalendarFindingResponse(finding.rule().name(), finding.severity().name(), finding.date(),
                finding.publicationIds(), finding.message());
    }

    private List<CalendarFinding> validate(SeriesContext context) {
        return CalendarValidator.validate(
                context.scheduled(),
                context.zone(),
                context.quietWeekdays(),
                context.rangeStart(),
                context.rangeEnd(),
                policyMapper.evaluationPolicy(),
                clock.instant());
    }

    private List<CalendarFinding> errorsInvolvingPublication(UUID ownerId, String seriesSlug, UUID publicationId) {
        return validate(ownerId, seriesSlug, null, null).stream()
                .filter(f -> f.severity() == FindingSeverity.ERROR && f.publicationIds().contains(publicationId))
                .toList();
    }

    private SeriesContext loadSeriesContext(UUID ownerId, String seriesSlug, LocalDate from, LocalDate to) {
        Series series = seriesRepository.findBySlug(ownerId, seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));
        List<Post> ordered = posts.listAllBySeries(ownerId, series.id());
        LocalDate rangeStart = from;
        LocalDate rangeEnd = to;
        ZoneId zone = series.timezone();
        if (rangeStart == null || rangeEnd == null) {
            if (ordered.isEmpty()) {
                LocalDate today = LocalDate.now(zone);
                rangeStart = rangeStart != null ? rangeStart : today;
                rangeEnd = rangeEnd != null ? rangeEnd : today;
            } else {
                List<LocalDate> planned = ordered.stream()
                        .map(Post::plannedDate)
                        .filter(date -> date != null)
                        .toList();
                if (planned.isEmpty()) {
                    List<LocalDate> scheduledDays = scheduledDays(ownerId, seriesSlug, zone);
                    if (scheduledDays.isEmpty()) {
                        LocalDate today = LocalDate.now(zone);
                        rangeStart = rangeStart != null ? rangeStart : today;
                        rangeEnd = rangeEnd != null ? rangeEnd : today;
                    } else {
                        LocalDate min = scheduledDays.stream().min(LocalDate::compareTo).orElseThrow();
                        LocalDate max = scheduledDays.stream().max(LocalDate::compareTo).orElseThrow();
                        rangeStart = rangeStart != null ? rangeStart : min;
                        rangeEnd = rangeEnd != null ? rangeEnd : max;
                    }
                } else {
                    LocalDate min = planned.stream().min(LocalDate::compareTo).orElseThrow();
                    LocalDate max = planned.stream().max(LocalDate::compareTo).orElseThrow();
                    rangeStart = rangeStart != null ? rangeStart : min;
                    rangeEnd = rangeEnd != null ? rangeEnd : max;
                }
            }
        }
        if (!series.quietWeekdays().isEmpty() && (from == null || to == null)) {
            List<LocalDate> scheduledDays = scheduledDays(ownerId, seriesSlug, zone);
            if (from == null) {
                rangeStart = scheduledDays.stream().filter(rangeStart::isAfter).min(LocalDate::compareTo)
                        .orElse(rangeStart);
            }
            if (to == null) {
                rangeEnd = scheduledDays.stream().filter(rangeEnd::isBefore).max(LocalDate::compareTo)
                        .orElse(rangeEnd);
            }
        }
        Instant instantFrom = rangeStart.atStartOfDay(zone).toInstant();
        Instant instantTo = rangeEnd.plusDays(1).atStartOfDay(zone).minusNanos(1).toInstant();
        List<Publication> rows = publications.findScheduledBySeries(ownerId, seriesSlug, instantFrom, instantTo);
        List<CalendarScheduledPublication> scheduled = rows.stream()
                .map(p -> toScheduled(p, p.scheduledAt()))
                .toList();
        return new SeriesContext(zone, series.quietWeekdays(), rangeStart, rangeEnd, scheduled);
    }

    private List<LocalDate> scheduledDays(UUID ownerId, String seriesSlug, ZoneId zone) {
        return publications.findScheduledBySeries(ownerId, seriesSlug, null, null)
                .stream()
                .map(p -> p.scheduledAt().atZone(zone).toLocalDate())
                .toList();
    }

    private static CalendarScheduledPublication toScheduled(Publication publication, Instant scheduledAt) {
        return new CalendarScheduledPublication(
                publication.id(),
                publication.postId(),
                publication.format(),
                publication.status(),
                scheduledAt);
    }

    private static Map<LocalDate, List<UUID>> groupByLocalDay(SeriesContext context) {
        Map<LocalDate, List<UUID>> grouped = new LinkedHashMap<>();
        List<CalendarScheduledPublication> sorted = context.scheduled().stream()
                .sorted(Comparator.comparing(CalendarScheduledPublication::scheduledAt))
                .toList();
        for (CalendarScheduledPublication pub : sorted) {
            LocalDate day = pub.scheduledAt().atZone(context.zone()).toLocalDate();
            grouped.computeIfAbsent(day, ignored -> new ArrayList<>()).add(pub.id());
        }
        return grouped;
    }

    private String seriesSlugForPost(UUID ownerId, UUID postId) {
        return posts.findById(ownerId, postId)
                .flatMap(post -> seriesRepository.findById(ownerId, post.seriesId()))
                .map(Series::slug)
                .orElse(null);
    }

    private static LocalTime slotTime(PublicationFormat format, CalendarEvaluationPolicy policy) {
        Network network = format.network();
        if (format == PublicationFormat.YOUTUBE_SHORT || format == PublicationFormat.YOUTUBE_VIDEO) {
            return policy.defaultSlots().get(Network.YOUTUBE);
        }
        return policy.defaultSlots().get(network);
    }

    public record CalendarView(Map<LocalDate, List<UUID>> days, List<CalendarFinding> findings) {
    }

    private record SeriesContext(
            ZoneId zone,
            Set<DayOfWeek> quietWeekdays,
            LocalDate rangeStart,
            LocalDate rangeEnd,
            List<CalendarScheduledPublication> scheduled) {
    }

}
