package dev.omatheusmesmo.ahem.application.web;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.content.CalendarService.CalendarView;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class CalendarUiService {

    private final CalendarService calendar;
    private final SeriesService seriesService;
    private final PublicationRepository publications;
    private final PostRepository posts;
    private final SeriesRepository seriesRepository;

    CalendarUiService(
            CalendarService calendar,
            SeriesService seriesService,
            PublicationRepository publications,
            PostRepository posts,
            SeriesRepository seriesRepository) {
        this.calendar = calendar;
        this.seriesService = seriesService;
        this.publications = publications;
        this.posts = posts;
        this.seriesRepository = seriesRepository;
    }

    @Transactional
    public Page build(UUID ownerId, String seriesSlug, String month, Network networkFilter) {
        List<Series> allSeries = seriesService.list(ownerId, PageRequest.first(100));
        String selected = seriesSlug == null || seriesSlug.isBlank()
                ? (allSeries.isEmpty() ? "" : allSeries.getFirst().slug())
                : seriesSlug;
        YearMonth yearMonth = month == null || month.isBlank()
                ? YearMonth.now()
                : YearMonth.parse(month);
        if (selected.isBlank()) {
            ZoneId defaultZone = ZoneId.of(Series.DEFAULT_TIMEZONE);
            return new Page(
                    allSeries,
                    "",
                    yearMonth.toString(),
                    defaultZone,
                    defaultZone.getId(),
                    List.of(),
                    List.of(),
                    Set.of(),
                    networkFilter);
        }
        LocalDate from = yearMonth.atDay(1);
        LocalDate to = yearMonth.atEndOfMonth();
        CalendarView view = calendar.calendar(ownerId, selected, from, to);
        Series series = seriesRepository.findBySlug(ownerId, selected).orElseThrow();
        ZoneId zone = series.timezone();
        List<EventRow> events = new ArrayList<>();
        for (Map.Entry<LocalDate, List<UUID>> entry : view.days().entrySet()) {
            LocalDate day = entry.getKey();
            for (UUID id : entry.getValue()) {
                publications.findById(ownerId, id).ifPresent(publication -> {
                    if (networkFilter != null && publication.network() != networkFilter) {
                        return;
                    }
                    events.add(toEvent(publication, day, zone));
                });
            }
        }
        events.sort((a, b) -> a.scheduledAt().compareTo(b.scheduledAt()));
        List<FindingRow> findings = view.findings().stream().map(CalendarUiService::toFinding).toList();
        Set<LocalDate> errorDays = new HashSet<>();
        for (CalendarFinding finding : view.findings()) {
            if (finding.severity() == FindingSeverity.ERROR && finding.date() != null) {
                errorDays.add(finding.date());
            }
        }
        return new Page(
                allSeries,
                selected,
                yearMonth.toString(),
                zone,
                zone.getId(),
                events,
                findings,
                errorDays,
                networkFilter);
    }

    private EventRow toEvent(Publication publication, LocalDate day, ZoneId zone) {
        String title = postTitle(publication);
        boolean movable = publication.status() == PublicationStatus.DRAFT
                || publication.status() == PublicationStatus.SCHEDULED;
        String scheduledAt = publication.scheduledAt() == null
                ? ""
                : publication.scheduledAt().atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
        return new EventRow(
                publication.id(),
                day,
                title,
                publication.network(),
                publication.status(),
                scheduledAt,
                movable);
    }

    private String postTitle(Publication publication) {
        if (publication.postId() == null) {
            return "Publication " + publication.id();
        }
        return posts.findById(publication.ownerId(), publication.postId()).map(Post::title)
                .orElse("Publication " + publication.id());
    }

    private static FindingRow toFinding(CalendarFinding finding) {
        return new FindingRow(finding.rule().name(), finding.severity().name(), finding.date(), finding.message());
    }

    public record Page(
            List<Series> seriesOptions,
            String seriesSlug,
            String month,
            ZoneId zone,
            String zoneId,
            List<EventRow> events,
            List<FindingRow> findings,
            Set<LocalDate> errorDays,
            Network networkFilter) {

        public boolean errorDay(LocalDate day) {
            return errorDays.contains(day);
        }
    }

    public record EventRow(
            UUID id,
            LocalDate day,
            String title,
            Network network,
            PublicationStatus status,
            String scheduledAt,
            boolean movable) {
    }

    public record FindingRow(String rule, String severity, LocalDate date, String message) {
    }
}
