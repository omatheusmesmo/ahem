package dev.omatheusmesmo.ahem.application.web;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
public class DashboardService {

    private static final int UPCOMING_LIMIT = 5;
    private static final int PUBLISHED_LIMIT = 5;
    private static final int ACCOUNT_LIMIT = 10;
    private static final int CALENDAR_ERROR_LIMIT = 10;
    private static final int SERIES_SCAN_LIMIT = 50;
    private static final DateTimeFormatter SCHEDULED_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm'Z'")
            .withZone(ZoneOffset.UTC);

    private final PublicationRepository publications;
    private final PostRepository posts;
    private final SocialAccountRepository accounts;
    private final SeriesRepository seriesRepository;
    private final CalendarService calendarService;
    private final Clock clock;

    DashboardService(
            PublicationRepository publications,
            PostRepository posts,
            SocialAccountRepository accounts,
            SeriesRepository seriesRepository,
            CalendarService calendarService,
            Clock clock) {
        this.publications = publications;
        this.posts = posts;
        this.accounts = accounts;
        this.seriesRepository = seriesRepository;
        this.calendarService = calendarService;
        this.clock = clock;
    }

    @Transactional
    public DashboardView snapshot(UUID ownerId) {
        Instant now = clock.instant();
        EnumMap<PublicationStatus, Long> rawCounts = publications.countByStatus(ownerId);
        List<StatusCount> counts = new ArrayList<>();
        for (PublicationStatus status : PublicationStatus.values()) {
            counts.add(new StatusCount(status, rawCounts.getOrDefault(status, 0L)));
        }
        List<ScheduledRow> upcoming = publications.findNextScheduled(ownerId, now, UPCOMING_LIMIT).stream()
                .map(this::toScheduledRow)
                .toList();
        List<PublishedRow> published = publications.findRecentlyPublished(ownerId, PUBLISHED_LIMIT).stream()
                .map(this::toPublishedRow)
                .toList();
        List<AccountRow> attention = listAccountsNeedingAttention(ownerId);
        List<CalendarErrorRow> calendarErrors = listCalendarErrors(ownerId);
        boolean hasAccounts = !accounts.list(ownerId, PageRequest.first(1)).isEmpty();
        boolean hasPosts = posts.existsByOwner(ownerId);
        return new DashboardView(counts, upcoming, published, attention, calendarErrors, hasAccounts, hasPosts);
    }

    private PublishedRow toPublishedRow(Publication publication) {
        return new PublishedRow(publication.id(), postTitle(publication), publication.network(),
                publication.publishedLink());
    }

    private String postTitle(Publication publication) {
        return Optional.ofNullable(publication.postId())
                .flatMap(postId -> posts.findById(publication.ownerId(), postId))
                .map(post -> post.title())
                .orElse("Publication " + publication.id());
    }

    private ScheduledRow toScheduledRow(Publication publication) {
        String when = publication.scheduledAt() == null ? "" : SCHEDULED_FORMAT.format(publication.scheduledAt());
        return new ScheduledRow(publication.id(), postTitle(publication), publication.network(), when);
    }

    private List<AccountRow> listAccountsNeedingAttention(UUID ownerId) {
        List<AccountRow> rows = new ArrayList<>();
        for (AccountStatus status : List.of(AccountStatus.NEEDS_REAUTH, AccountStatus.DISABLED)) {
            for (SocialAccount account : accounts.listByStatus(ownerId, status, PageRequest.first(ACCOUNT_LIMIT))) {
                rows.add(new AccountRow(account.id(), account.network(), account.handle(), account.displayName(), status));
                if (rows.size() >= ACCOUNT_LIMIT) {
                    return rows;
                }
            }
        }
        return rows;
    }

    private List<CalendarErrorRow> listCalendarErrors(UUID ownerId) {
        List<CalendarErrorRow> rows = new ArrayList<>();
        for (Series series : seriesRepository.list(ownerId, PageRequest.first(SERIES_SCAN_LIMIT))) {
            for (CalendarFinding finding : calendarService.validate(ownerId, series.slug(), null, null)) {
                if (finding.severity() != FindingSeverity.ERROR) {
                    continue;
                }
                rows.add(new CalendarErrorRow(series.slug(), finding.rule().name(), finding.message()));
                if (rows.size() >= CALENDAR_ERROR_LIMIT) {
                    return rows;
                }
            }
        }
        return rows;
    }

    public record DashboardView(
            List<StatusCount> counts,
            List<ScheduledRow> upcoming,
            List<PublishedRow> published,
            List<AccountRow> attention,
            List<CalendarErrorRow> calendarErrors,
            boolean hasAccounts,
            boolean hasPosts) {
    }

    public record StatusCount(PublicationStatus status, long count) {
    }

    public record ScheduledRow(UUID id, String postTitle, Network network, String scheduledAt) {
    }

    public record PublishedRow(UUID id, String postTitle, Network network, String link) {
    }

    public record AccountRow(UUID id, Network network, String handle, String displayName, AccountStatus status) {
    }

    public record CalendarErrorRow(String seriesSlug, String rule, String message) {
    }
}
