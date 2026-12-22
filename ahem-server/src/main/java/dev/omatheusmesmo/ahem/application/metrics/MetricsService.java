package dev.omatheusmesmo.ahem.application.metrics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.api.MetricsComparisonGroupResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class MetricsService {

    private static final DateTimeFormatter LOCAL_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int AVG_SCALE = 2;
    private static final String UNEQUAL_NOTE = "Groups have different sizes; treat this comparison as directional only.";

    private final PublicationRepository publications;
    private final SeriesRepository seriesRepository;
    private final PostRepository posts;
    private final MetricSnapshotRepository snapshots;
    private final MetricsCollectionJob collectionJob;
    private final ManualTasks manualTasks;
    private final Clock clock;

    public MetricsService(
            PublicationRepository publications,
            SeriesRepository seriesRepository,
            PostRepository posts,
            MetricSnapshotRepository snapshots,
            MetricsCollectionJob collectionJob,
            ManualTasks manualTasks,
            Clock clock) {
        this.publications = publications;
        this.seriesRepository = seriesRepository;
        this.posts = posts;
        this.snapshots = snapshots;
        this.collectionJob = collectionJob;
        this.manualTasks = manualTasks;
        this.clock = clock;
    }

    public List<MetricSnapshot> listSnapshots(UUID ownerId, UUID publicationId) {
        requirePublication(ownerId, publicationId);
        return snapshots.findByPublication(ownerId, publicationId);
    }

    public MetricSnapshot collectNow(UUID ownerId, UUID publicationId) {
        Publication publication = requirePublication(ownerId, publicationId);
        if (publication.status() != PublicationStatus.PUBLISHED) {
            throw new DomainException("Metrics can only be collected for PUBLISHED publications, current status is "
                    + publication.status());
        }
        return collectionJob.collectNow(publication);
    }

    @Transactional
    public MetricSnapshot saveManual(UUID ownerId, UUID publicationId, Integer hoursAfterPublish, MetricValues values,
            String note) {
        Publication publication = requirePublication(ownerId, publicationId);
        Instant now = clock.instant();
        MetricSnapshot snapshot = new MetricSnapshot(
                UUID.randomUUID(),
                publicationId,
                now,
                hoursAfterPublish,
                values,
                MetricSource.MANUAL,
                normalizeNote(note));
        MetricSnapshot saved = snapshots.save(ownerId, snapshot);
        if (publication.network() == Network.LINKEDIN) {
            manualTasks.closeOpenLinkedInMetrics(ownerId, publicationId);
        }
        return saved;
    }

    public SeriesMetricsResponse seriesMetrics(UUID ownerId, String seriesSlug) {
        Series series = seriesRepository.findBySlug(ownerId, seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));
        int mainHours = collectionJob.mainCheckpointHours();
        List<Publication> published = publications.findPublishedBySeries(ownerId, seriesSlug);
        if (published.isEmpty()) {
            return new SeriesMetricsResponse(
                    series.slug(),
                    series.timezone().getId(),
                    mainHours,
                    MetricsCsv.DERIVED_METRICS_DISCLOSURE,
                    List.of());
        }

        Map<UUID, Post> postById = new HashMap<>();
        for (Post post : posts.listAllBySeries(ownerId, series.id())) {
            postById.put(post.id(), post);
        }

        List<UUID> publicationIds = published.stream().map(Publication::id).toList();
        Map<UUID, List<MetricSnapshot>> snapshotsByPublication = new HashMap<>();
        for (MetricSnapshot snapshot : snapshots.findByPublications(ownerId, publicationIds)) {
            snapshotsByPublication.computeIfAbsent(snapshot.publicationId(), ignored -> new ArrayList<>())
                    .add(snapshot);
        }

        ZoneId zone = series.timezone();
        Map<LocalDate, String> linkedinFormatByDate = indexLinkedInFormats(published, zone);

        List<SeriesMetricRowResponse> rows = new ArrayList<>(published.size());
        for (Publication publication : published) {
            Post post = publication.postId() == null ? null : postById.get(publication.postId());
            List<MetricSnapshot> pubSnapshots = snapshotsByPublication.getOrDefault(publication.id(), List.of());
            EffectiveMetrics effective = resolveEffective(pubSnapshots, mainHours);
            MetricValues values = effective.values();
            LocalDate localDate = publication.publishedAt() == null
                    ? null
                    : publication.publishedAt().atZone(zone).toLocalDate();
            String postedAtLocal = publication.publishedAt() == null
                    ? null
                    : LOCAL_TIMESTAMP.format(publication.publishedAt().atZone(zone));
            String postCode = post == null ? null : String.format(Locale.ROOT, "%02d", post.ordinal());
            Integer postOrdinal = post == null ? null : post.ordinal();

            rows.add(new SeriesMetricRowResponse(
                    publication.id(),
                    postOrdinal,
                    postCode,
                    NetworkClientSettings.slug(publication.network()),
                    formatLabel(publication.format()),
                    postedAtLocal,
                    localDate == null ? null : linkedinFormatByDate.get(localDate),
                    mainHours,
                    values.impressions(),
                    values.likes(),
                    values.comments(),
                    values.reposts(),
                    values.saves(),
                    values.profileVisits(),
                    values.follows(),
                    values.linkClicks(),
                    values.videoViews(),
                    values.avgWatchSeconds(),
                    values.savesPer1000(),
                    values.likesPer1000(),
                    values.commentsPer1000(),
                    values.repostsPer1000(),
                    values.profileVisitsPer1000(),
                    values.followsPer1000(),
                    values.linkClicksPer1000(),
                    effective.note()));
        }

        return new SeriesMetricsResponse(
                series.slug(),
                zone.getId(),
                mainHours,
                MetricsCsv.DERIVED_METRICS_DISCLOSURE,
                rows);
    }

    public String seriesMetricsCsv(UUID ownerId, String seriesSlug) {
        return MetricsCsv.format(seriesMetrics(ownerId, seriesSlug).rows());
    }

    public MetricsComparisonResponse compare(UUID ownerId, String seriesSlug, String rawGroupBy) {
        String groupBy = normalizeGroupBy(rawGroupBy);
        Function<SeriesMetricRowResponse, String> classifier = classifierFor(groupBy);
        SeriesMetricsResponse summary = seriesMetrics(ownerId, seriesSlug);

        Map<String, List<SeriesMetricRowResponse>> grouped = new LinkedHashMap<>();
        for (SeriesMetricRowResponse row : summary.rows()) {
            String key = classifier.apply(row);
            if (key == null || key.isBlank()) {
                continue;
            }
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
        }

        List<MetricsComparisonGroupResponse> groups = new ArrayList<>(grouped.size());
        int minCount = Integer.MAX_VALUE;
        int maxCount = Integer.MIN_VALUE;
        for (Map.Entry<String, List<SeriesMetricRowResponse>> entry : grouped.entrySet()) {
            List<SeriesMetricRowResponse> bucket = entry.getValue();
            int count = bucket.size();
            minCount = Math.min(minCount, count);
            maxCount = Math.max(maxCount, count);
            groups.add(new MetricsComparisonGroupResponse(
                    entry.getKey(),
                    count,
                    average(bucket, SeriesMetricRowResponse::savesPer1000),
                    average(bucket, SeriesMetricRowResponse::likesPer1000),
                    average(bucket, SeriesMetricRowResponse::commentsPer1000),
                    average(bucket, SeriesMetricRowResponse::repostsPer1000),
                    average(bucket, SeriesMetricRowResponse::profileVisitsPer1000),
                    average(bucket, SeriesMetricRowResponse::followsPer1000),
                    average(bucket, SeriesMetricRowResponse::linkClicksPer1000)));
        }

        boolean unequal = groups.size() >= 2 && minCount != maxCount;
        return new MetricsComparisonResponse(
                summary.series(),
                groupBy,
                summary.checkpointHours(),
                unequal,
                unequal ? UNEQUAL_NOTE : null,
                MetricsCsv.DERIVED_METRICS_DISCLOSURE,
                groups);
    }

    static EffectiveMetrics resolveEffective(List<MetricSnapshot> snapshots, int checkpointHours) {
        List<MetricSnapshot> ordered = snapshots.stream()
                .sorted(Comparator.comparing(MetricSnapshot::capturedAt).thenComparing(MetricSnapshot::id))
                .toList();

        MetricValues values = MetricValues.empty();
        String collectedNote = null;
        String manualNote = null;

        for (MetricSnapshot snapshot : ordered) {
            if (snapshot.source() == MetricSource.MANUAL) {
                continue;
            }
            if (snapshot.hoursAfterPublish() != null && snapshot.hoursAfterPublish() == checkpointHours) {
                values = snapshot.values();
                collectedNote = normalizeNote(snapshot.note());
            }
        }

        for (MetricSnapshot snapshot : ordered) {
            if (snapshot.source() != MetricSource.MANUAL) {
                continue;
            }
            if (snapshot.hoursAfterPublish() == null || snapshot.hoursAfterPublish() == checkpointHours) {
                values = values.mergeWithOverride(snapshot.values());
                String candidateNote = normalizeNote(snapshot.note());
                if (candidateNote != null) {
                    manualNote = candidateNote;
                }
            }
        }

        String effectiveNote = manualNote != null ? manualNote : collectedNote;
        return new EffectiveMetrics(values, effectiveNote);
    }

    public static String formatLabel(PublicationFormat format) {
        return switch (format) {
            case INSTAGRAM_CAROUSEL, LINKEDIN_DOCUMENT -> "carousel";
            case LINKEDIN_VIDEO -> "video";
            case LINKEDIN_POST -> "post";
            case X_THREAD -> "thread";
            case INSTAGRAM_REEL -> "reel";
            case INSTAGRAM_IMAGE -> "image";
            case YOUTUBE_SHORT -> "short";
            case YOUTUBE_VIDEO -> "long";
        };
    }

    private static Map<LocalDate, String> indexLinkedInFormats(List<Publication> published, ZoneId zone) {
        Map<LocalDate, String> byDate = new HashMap<>();
        List<Publication> ordered = published.stream()
                .filter(pub -> pub.network() == Network.LINKEDIN && pub.publishedAt() != null)
                .sorted(Comparator.comparing(Publication::publishedAt).thenComparing(Publication::id))
                .toList();
        for (Publication publication : ordered) {
            LocalDate date = publication.publishedAt().atZone(zone).toLocalDate();
            byDate.putIfAbsent(date, formatLabel(publication.format()));
        }
        return byDate;
    }

    private static String normalizeGroupBy(String rawGroupBy) {
        if (rawGroupBy == null || rawGroupBy.isBlank()) {
            return "linkedin_format";
        }
        String normalized = rawGroupBy.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "linkedin_format", "network", "format" -> normalized;
            default -> throw new DomainException("Unsupported comparison group: " + rawGroupBy
                    + " (expected linkedin_format, network or format)");
        };
    }

    private static Function<SeriesMetricRowResponse, String> classifierFor(String groupBy) {
        return switch (groupBy) {
            case "linkedin_format" -> SeriesMetricRowResponse::linkedinFormat;
            case "network" -> SeriesMetricRowResponse::network;
            case "format" -> SeriesMetricRowResponse::format;
            default -> throw new IllegalStateException("Unexpected groupBy: " + groupBy);
        };
    }

    private static BigDecimal average(List<SeriesMetricRowResponse> rows,
            Function<SeriesMetricRowResponse, BigDecimal> extractor) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (SeriesMetricRowResponse row : rows) {
            BigDecimal value = extractor.apply(row);
            if (value != null) {
                sum = sum.add(value);
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        return sum.divide(BigDecimal.valueOf(count), AVG_SCALE, RoundingMode.HALF_UP);
    }

    private static String normalizeNote(String note) {
        if (note == null || note.isBlank()) {
            return null;
        }
        return note;
    }

    private Publication requirePublication(UUID ownerId, UUID publicationId) {
        return publications.findById(ownerId, publicationId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no publication " + publicationId));
    }

    record EffectiveMetrics(MetricValues values, String note) {
    }
}
