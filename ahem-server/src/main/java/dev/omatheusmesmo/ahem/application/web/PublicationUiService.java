package dev.omatheusmesmo.ahem.application.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.api.YouTubeNotice;
import dev.omatheusmesmo.ahem.application.content.AllowedActions;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.content.PublicationService.PublicationDetail;
import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Cursor;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Filter;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.SearchPage;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublishingCapsConfig;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
public class PublicationUiService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final DateTimeFormatter HELD_UNTIL = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("UTC"));

    private final PublicationService publications;
    private final PublicationRepository publicationRepository;
    private final PostRepository posts;
    private final SeriesRepository seriesRepository;
    private final MediaService media;
    private final PublishingCapsConfig publishing;
    private final AccountService accounts;
    private final Clock clock;

    PublicationUiService(
            PublicationService publications,
            PublicationRepository publicationRepository,
            PostRepository posts,
            SeriesRepository seriesRepository,
            MediaService media,
            PublishingCapsConfig publishing,
            AccountService accounts,
            Clock clock) {
        this.accounts = accounts;
        this.publishing = publishing;
        this.clock = clock;
        this.publications = publications;
        this.publicationRepository = publicationRepository;
        this.posts = posts;
        this.seriesRepository = seriesRepository;
        this.media = media;
    }

    @Transactional
    public ListPage list(UUID ownerId,
            PublicationStatus status,
            Network network,
            String seriesSlug,
            String cursorCreatedAt,
            String cursorId,
            Set<String> roles) {
        Cursor cursor = parseCursor(cursorCreatedAt, cursorId);
        Filter filter = new Filter(status, network, null, blankToNull(seriesSlug), null, null);
        SearchPage page = publications.search(ownerId, filter, cursor, DEFAULT_PAGE_SIZE);
        List<Row> rows = page.items().stream().map(this::toRow).toList();
        String nextCreatedAt = page.nextCursor() == null ? null : page.nextCursor().createdAt().toString();
        String nextId = page.nextCursor() == null ? null : page.nextCursor().id().toString();
        boolean canBulkApprove = roles.contains("approver");
        return new ListPage(rows, nextCreatedAt, nextId, canBulkApprove, status, network, seriesSlug);
    }

    @Transactional
    public DetailPage detail(UUID ownerId, UUID id, Set<String> roles) {
        PublicationDetail loaded = publications.getDetail(ownerId, id);
        Publication publication = loaded.publication();
        Context context = contextFor(publication);
        List<String> actions = AllowedActions.forCaller(publication.status(), roles);
        boolean longPosts = accounts.findById(ownerId, publication.accountId())
                .map(SocialAccount::longPosts)
                .orElse(false);
        List<ItemRow> items = publication.items().stream()
                .map(item -> toItemRow(publication.ownerId(), publication.format(), longPosts, item)).toList();
        List<StepRow> steps = loaded.steps().stream().map(PublicationUiService::toStep).toList();
        boolean editableAi = publication.status() == PublicationStatus.DRAFT
                || publication.status() == PublicationStatus.SCHEDULED;
        boolean youTube = publication.network() == Network.YOUTUBE;
        boolean altTextSupported = publication.format() == PublicationFormat.INSTAGRAM_IMAGE;
        boolean mediaAltTextSupported = publication.format() == PublicationFormat.LINKEDIN_POST;
        boolean canEdit = actions.contains("edit");
        boolean canSchedule = actions.contains("schedule");
        return new DetailPage(
                publication.id(),
                publication.version(),
                publication.status(),
                publication.network(),
                publication.format(),
                context.postTitle(),
                context.seriesSlug(),
                context.zone().getId(),
                formatInstant(publication.scheduledAt(), context.zone()),
                publication.aiGenerated(),
                editableAi,
                publication.madeForKids(),
                publication.postLink(),
                publication.failureReason(),
                items,
                steps,
                actions,
                youTube,
                canEdit,
                canSchedule,
                altTextSupported,
                mediaAltTextSupported,
                cancelWindow(publication, context.zone()),
                publication.postId());
    }

    private String cancelWindow(Publication publication, ZoneId zone) {
        Instant now = clock.instant();
        return publication.heldUntil(publishing.gracePeriod())
                .filter(now::isBefore)
                .map(until -> "Goes out in " + remaining(Duration.between(now, until)) + ", at "
                        + HELD_UNTIL.format(until.atZone(zone)) + " (" + zone.getId() + ").")
                .orElse(null);
    }

    private static String remaining(Duration left) {
        long seconds = Math.max(1, left.plusNanos(999_999_999).toSeconds());
        return seconds < 60 ? seconds + " s" : (seconds / 60) + " min " + (seconds % 60) + " s";
    }

    @Transactional
    public List<BulkRow> bulkRows(UUID ownerId, List<UUID> ids) {
        return publicationRepository.findByIds(ownerId, ids).stream().map(this::toBulkRow).toList();
    }

    private BulkRow toBulkRow(Publication publication) {
        Context context = contextFor(publication);
        return new BulkRow(
                publication.id(),
                context.postTitle(),
                publication.network(),
                publication.status(),
                formatInstant(publication.scheduledAt(), context.zone()),
                publication.aiGenerated(),
                publication.version());
    }

    private Row toRow(Publication publication) {
        Context context = contextFor(publication);
        return new Row(
                publication.id(),
                context.postTitle(),
                publication.network(),
                publication.status(),
                formatInstant(publication.scheduledAt(), context.zone()),
                publication.publishedLink());
    }

    private ItemRow toItemRow(UUID ownerId, PublicationFormat format, boolean longPosts, PublicationItem item) {
        Integer xLength = format == PublicationFormat.X_THREAD ? XTextLength.length(item.text()) : null;
        Integer xMax = format == PublicationFormat.X_THREAD ? XTextLength.maxLength(longPosts) : null;
        boolean single = item.media().size() == 1;
        List<MediaRow> media = item.media().stream()
                .map(attachment -> toMedia(ownerId, attachment, single ? item.altText() : null))
                .toList();
        return new ItemRow(item.position(), item.title(), item.text(), item.altText(), xLength, xMax, media);
    }

    private MediaRow toMedia(UUID ownerId, PublicationItemMedia attachment, String itemAltText) {
        String editAltText = attachment.altText() != null ? attachment.altText() : itemAltText;
        String url = "/ui/media/" + attachment.mediaAssetId() + "/content";
        return media.findById(ownerId, attachment.mediaAssetId())
                .map(asset -> mediaRow(attachment, editAltText, url, asset))
                .orElseGet(() -> new MediaRow(
                        attachment.mediaAssetId(),
                        attachment.position(),
                        attachment.altText(),
                        editAltText,
                        attachment.role().name(),
                        url,
                        "",
                        null,
                        null,
                        null,
                        false,
                        false,
                        false,
                        false));
    }

    private static MediaRow mediaRow(PublicationItemMedia attachment, String editAltText, String url,
            MediaAsset asset) {
        String type = asset.contentType();
        boolean image = type.startsWith("image/");
        boolean video = type.startsWith("video/");
        boolean pdf = "application/pdf".equals(type);
        return new MediaRow(
                attachment.mediaAssetId(),
                attachment.position(),
                attachment.altText(),
                editAltText,
                attachment.role().name(),
                url,
                type,
                asset.durationMs(),
                asset.width(),
                asset.height(),
                video,
                image,
                pdf,
                asset.purged());
    }

    private static StepRow toStep(PublicationStep step) {
        return new StepRow(step.action(), step.status().name(), step.attempts(), step.lastError());
    }

    private Context contextFor(Publication publication) {
        String postTitle = "Publication";
        String seriesSlug = "";
        ZoneId zone = ZoneId.of(Series.DEFAULT_TIMEZONE);
        if (publication.postId() != null) {
            Optional<Post> post = posts.findById(publication.ownerId(), publication.postId());
            if (post.isPresent()) {
                postTitle = post.get().title();
                Optional<Series> series = seriesRepository.findById(publication.ownerId(), post.get().seriesId());
                if (series.isPresent()) {
                    seriesSlug = series.get().slug();
                    zone = series.get().timezone();
                }
            }
        }
        return new Context(postTitle, seriesSlug, zone);
    }

    private static String formatInstant(Instant instant, ZoneId zone) {
        if (instant == null) {
            return "";
        }
        return instant.atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                + " ("
                + zone.getId()
                + ")";
    }

    private static Cursor parseCursor(String createdAt, String id) {
        if (createdAt == null || id == null || createdAt.isBlank() || id.isBlank()) {
            return null;
        }
        return new Cursor(Instant.parse(createdAt), UUID.fromString(id));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record Context(String postTitle, String seriesSlug, ZoneId zone) {
    }

    public record ListPage(
            List<Row> rows,
            String nextCursorCreatedAt,
            String nextCursorId,
            boolean canBulkApprove,
            PublicationStatus filterStatus,
            Network filterNetwork,
            String filterSeriesSlug) {
    }

    public record Row(
            UUID id,
            String postTitle,
            Network network,
            PublicationStatus status,
            String scheduledAt,
            String link) {
    }

    public record DetailPage(
            UUID id,
            Long version,
            PublicationStatus status,
            Network network,
            PublicationFormat format,
            String postTitle,
            String seriesSlug,
            String timezoneId,
            String scheduledAt,
            boolean aiGenerated,
            boolean editableAi,
            Boolean madeForKids,
            String link,
            String failureReason,
            List<ItemRow> items,
            List<StepRow> steps,
            List<String> actions,
            boolean youTube,
            boolean canEdit,
            boolean canSchedule,
            boolean altTextSupported,
            boolean mediaAltTextSupported,
            String cancelWindow,
            UUID postId) {

        public String youTubeUploadNotice() {
            return YouTubeNotice.UPLOAD;
        }
    }

    public record ItemRow(
            int position,
            String title,
            String text,
            String altText,
            Integer xLength,
            Integer xMax,
            List<MediaRow> media) {
    }

    public record MediaRow(
            UUID id,
            int position,
            String altText,
            String editAltText,
            String role,
            String contentUrl,
            String contentType,
            Long durationMs,
            Integer width,
            Integer height,
            boolean video,
            boolean image,
            boolean pdf,
            boolean removed) {
    }

    public record StepRow(String action, String status, int attempts, String lastError) {
    }

    public record BulkRow(
            UUID id,
            String postTitle,
            Network network,
            PublicationStatus status,
            String scheduledAt,
            boolean aiGenerated,
            Long version) {
    }

    public static List<UUID> parseIds(String[] ids) {
        if (ids == null || ids.length == 0) {
            return List.of();
        }
        List<UUID> parsed = new ArrayList<>();
        for (String raw : ids) {
            if (raw != null && !raw.isBlank()) {
                parsed.add(UUID.fromString(raw.trim()));
            }
        }
        return List.copyOf(parsed);
    }

    /**
     * Reads the {@code id:version} pairs of the publications a confirmation page showed.
     */
    public static Map<UUID, Long> parseReviewed(List<String> reviewed) {
        Map<UUID, Long> versions = new HashMap<>();
        for (String raw : reviewed == null ? List.<String> of() : reviewed) {
            int colon = raw.indexOf(':');
            if (colon < 0) {
                throw new IllegalArgumentException("Not an id and a version: " + raw);
            }
            versions.put(UUID.fromString(raw.substring(0, colon)), Long.parseLong(raw.substring(colon + 1)));
        }
        return Map.copyOf(versions);
    }
}
