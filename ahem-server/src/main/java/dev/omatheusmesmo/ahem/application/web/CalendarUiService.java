package dev.omatheusmesmo.ahem.application.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.content.CalendarService.CalendarView;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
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

    private static final DateTimeFormatter MONTH_TITLE = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SLOT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter CLOCK_TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int FIRST_YEAR = 1;
    private static final int LAST_YEAR = 9999;

    private final CalendarService calendar;
    private final SeriesService seriesService;
    private final PublicationRepository publications;
    private final PostRepository posts;
    private final SeriesRepository seriesRepository;
    private final Clock clock;
    private final AccountService accounts;

    CalendarUiService(
            CalendarService calendar,
            SeriesService seriesService,
            PublicationRepository publications,
            PostRepository posts,
            SeriesRepository seriesRepository,
            Clock clock,
            AccountService accounts) {
        this.accounts = accounts;
        this.clock = clock;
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
        if (selected.isBlank()) {
            ZoneId defaultZone = ZoneId.of(Series.DEFAULT_TIMEZONE);
            return page(allSeries, "", month, defaultZone, List.of(), List.of(), Set.of(), networkFilter);
        }
        Series series = seriesRepository.findBySlug(ownerId, selected)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + selected));
        ZoneId zone = series.timezone();
        YearMonth yearMonth = requestedMonth(month, zone);
        CalendarView view = calendar.calendar(ownerId, selected, yearMonth.atDay(1), yearMonth.atEndOfMonth());
        Map<UUID, Instant> endings = accounts.expiry(ownerId, PageRequest.first(PageRequest.MAX_SIZE)).stream()
                .filter(health -> !health.renewable() && health.connectionExpiresAt() != null)
                .collect(Collectors.toMap(health -> health.account().id(), AccountHealth::connectionExpiresAt));
        List<EventRow> events = new ArrayList<>();
        for (Map.Entry<LocalDate, List<UUID>> entry : view.days().entrySet()) {
            LocalDate day = entry.getKey();
            for (UUID id : entry.getValue()) {
                publications.findById(ownerId, id).ifPresent(publication -> {
                    if (networkFilter != null && publication.network() != networkFilter) {
                        return;
                    }
                    events.add(toEvent(publication, day, zone, endings.get(publication.accountId())));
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
        return page(allSeries, selected, month, zone, events, findings, errorDays, networkFilter);
    }

    private Page page(List<Series> allSeries, String selected, String month, ZoneId zone, List<EventRow> events,
            List<FindingRow> findings, Set<LocalDate> errorDays, Network networkFilter) {
        YearMonth yearMonth = requestedMonth(month, zone);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        Map<LocalDate, List<EventRow>> eventsByDay = events.stream().collect(Collectors.groupingBy(EventRow::day));
        return new Page(
                allSeries,
                selected,
                yearMonth.toString(),
                MONTH_TITLE.format(yearMonth),
                zone,
                zone.getId(),
                CalendarMonthGrid.weeks(yearMonth, today, eventsByDay, errorDays),
                findings,
                events.isEmpty(),
                networkFilter,
                monthLink(selected, yearMonth.minusMonths(1), networkFilter),
                monthLink(selected, YearMonth.from(today), networkFilter),
                monthLink(selected, yearMonth.plusMonths(1), networkFilter));
    }

    private YearMonth requestedMonth(String raw, ZoneId zone) {
        YearMonth current = YearMonth.from(LocalDate.ofInstant(clock.instant(), zone));
        if (raw == null || raw.isBlank()) {
            return current;
        }
        try {
            YearMonth parsed = YearMonth.parse(raw);
            return parsed.getYear() < FIRST_YEAR || parsed.getYear() > LAST_YEAR ? current : parsed;
        } catch (DateTimeParseException invalid) {
            return current;
        }
    }

    private static String monthLink(String slug, YearMonth month, Network network) {
        String link = "/ui/calendar?series=" + URLEncoder.encode(slug, StandardCharsets.UTF_8) + "&month=" + month;
        return network == null ? link : link + "&network=" + network.name();
    }

    private EventRow toEvent(Publication publication, LocalDate day, ZoneId zone, Instant connectionEnds) {
        String title = postTitle(publication);
        boolean movable = publication.status() == PublicationStatus.DRAFT
                || publication.status() == PublicationStatus.SCHEDULED;
        String scheduledAt = publication.scheduledAt() == null
                ? ""
                : publication.scheduledAt().atZone(zone).format(SLOT);
        String time = publication.scheduledAt() == null
                ? ""
                : publication.scheduledAt().atZone(zone).format(CLOCK_TIME);
        return new EventRow(
                publication.id(),
                day,
                title,
                publication.network(),
                publication.status(),
                time,
                scheduledAt,
                movable,
                publication.publishedLink(),
                pastExpiry(publication, connectionEnds)
                        ? connectionEnds.atZone(zone).toLocalDate().toString()
                        : null);
    }

    private static boolean pastExpiry(Publication publication, Instant connectionEnds) {
        boolean waiting = publication.status() == PublicationStatus.DRAFT
                || publication.status() == PublicationStatus.SCHEDULED
                || publication.status() == PublicationStatus.APPROVED;
        return waiting && connectionEnds != null && publication.scheduledAt() != null
                && publication.scheduledAt().isAfter(connectionEnds);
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
            String monthTitle,
            ZoneId zone,
            String zoneId,
            List<Week> weeks,
            List<FindingRow> findings,
            boolean empty,
            Network networkFilter,
            String previousLink,
            String todayLink,
            String nextLink) {
    }

    public record Week(List<Day> days, boolean quiet) {
    }

    public record Day(
            String date,
            int number,
            String name,
            boolean inMonth,
            boolean today,
            boolean error,
            boolean busy,
            List<EventRow> events) {
    }

    public record EventRow(
            UUID id,
            LocalDate day,
            String title,
            Network network,
            PublicationStatus status,
            String time,
            String scheduledAt,
            boolean movable,
            String link,
            String connectionExpires) {
    }

    public record FindingRow(String rule, String severity, LocalDate date, String message) {
    }
}
