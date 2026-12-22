package dev.omatheusmesmo.ahem.application.web;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.api.MetricsComparisonGroupResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.metrics.MetricsCsv;
import dev.omatheusmesmo.ahem.application.metrics.MetricsService;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.runtime.annotations.RegisterForReflection;

@ApplicationScoped
public class MetricsUiService {

    private static final String DEFAULT_GROUP_BY = "linkedin_format";

    private final SeriesService seriesService;
    private final MetricsService metricsService;
    private final MetricSnapshotRepository snapshots;

    MetricsUiService(
            SeriesService seriesService,
            MetricsService metricsService,
            MetricSnapshotRepository snapshots) {
        this.seriesService = seriesService;
        this.metricsService = metricsService;
        this.snapshots = snapshots;
    }

    @Transactional
    public Page build(UUID ownerId, String seriesSlug, String rawGroupBy) {
        List<Series> allSeries = seriesService.list(ownerId, PageRequest.first(100));
        String selected = resolveSeriesSlug(seriesSlug, allSeries);
        String groupBy = rawGroupBy == null || rawGroupBy.isBlank() ? DEFAULT_GROUP_BY : rawGroupBy.strip();
        if (selected.isBlank()) {
            return new Page(
                    allSeries,
                    "",
                    Series.DEFAULT_TIMEZONE,
                    0,
                    groupBy,
                    false,
                    null,
                    MetricsCsv.DERIVED_METRICS_DISCLOSURE,
                    List.of(),
                    null,
                    List.of());
        }

        SeriesMetricsResponse summary = metricsService.seriesMetrics(ownerId, selected);
        MetricsComparisonResponse comparison = metricsService.compare(ownerId, selected, groupBy);

        List<UUID> publicationIds = summary.rows().stream()
                .map(SeriesMetricRowResponse::publicationId)
                .toList();
        Set<UUID> manualPublications = findManualPublications(ownerId, publicationIds, summary.checkpointHours());

        List<ComparisonCard> cards = comparison.groups().stream()
                .map(MetricsUiService::toComparisonCard)
                .toList();

        List<RowView> rows = new ArrayList<>(summary.rows().size());
        for (SeriesMetricRowResponse row : summary.rows()) {
            rows.add(toRowView(row, manualPublications.contains(row.publicationId())));
        }

        String chartSvg = MetricsChartSvg.render(summary.rows());

        return new Page(
                allSeries,
                summary.series(),
                summary.timezone(),
                summary.checkpointHours(),
                comparison.groupBy(),
                comparison.unequalGroupSizes(),
                comparison.interpretationNote(),
                comparison.derivedMetricsDisclosure(),
                cards,
                chartSvg,
                rows);
    }

    @Transactional
    public CsvExport exportCsv(UUID ownerId, String seriesSlug) {
        List<Series> allSeries = seriesService.list(ownerId, PageRequest.first(100));
        String selected = resolveSeriesSlug(seriesSlug, allSeries);
        String csv = metricsService.seriesMetricsCsv(ownerId, selected);
        return new CsvExport(selected, csv);
    }

    private Set<UUID> findManualPublications(UUID ownerId, List<UUID> publicationIds, int checkpointHours) {
        if (publicationIds.isEmpty()) {
            return Set.of();
        }
        Set<UUID> manual = new HashSet<>();
        for (MetricSnapshot snapshot : snapshots.findByPublications(ownerId, publicationIds)) {
            if (snapshot.source() == MetricSource.MANUAL
                    && (snapshot.hoursAfterPublish() == null || snapshot.hoursAfterPublish() == checkpointHours)) {
                manual.add(snapshot.publicationId());
            }
        }
        return manual;
    }

    private static String resolveSeriesSlug(String requested, List<Series> allSeries) {
        if (requested != null && !requested.isBlank()) {
            return requested.strip();
        }
        return allSeries.isEmpty() ? "" : allSeries.getFirst().slug();
    }

    private static ComparisonCard toComparisonCard(MetricsComparisonGroupResponse group) {
        return new ComparisonCard(
                group.group(),
                group.count(),
                displayDecimal(group.avgSavesPer1000()),
                displayDecimal(group.avgLikesPer1000()),
                displayDecimal(group.avgCommentsPer1000()),
                displayDecimal(group.avgRepostsPer1000()),
                displayDecimal(group.avgProfileVisitsPer1000()),
                displayDecimal(group.avgFollowsPer1000()),
                displayDecimal(group.avgLinkClicksPer1000()));
    }

    private static RowView toRowView(SeriesMetricRowResponse row, boolean manual) {
        return new RowView(
                row.publicationId(),
                displayText(row.post()),
                displayText(row.network()),
                displayText(row.format()),
                displayText(row.postedAtLocal()),
                displayText(row.linkedinFormat()),
                displayLong(row.impressions()),
                displayLong(row.likes()),
                displayLong(row.comments()),
                displayLong(row.reposts()),
                displayLong(row.saves()),
                displayLong(row.profileVisits()),
                displayLong(row.follows()),
                displayLong(row.linkClicks()),
                displayLong(row.videoViews()),
                displayDecimal(row.avgWatchSeconds()),
                displayDecimal(row.savesPer1000()),
                displayText(row.notes()),
                manual,
                rawNumber(row.impressions()),
                rawNumber(row.likes()),
                rawNumber(row.comments()),
                rawNumber(row.reposts()),
                rawNumber(row.saves()),
                rawNumber(row.profileVisits()),
                rawNumber(row.follows()),
                rawNumber(row.linkClicks()),
                rawNumber(row.videoViews()),
                rawDecimal(row.avgWatchSeconds()),
                row.notes() == null ? "" : row.notes());
    }

    private static String displayText(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static String displayLong(Long value) {
        return value == null ? "-" : Long.toString(value);
    }

    private static String displayDecimal(BigDecimal value) {
        return value == null ? "-" : value.toPlainString();
    }

    private static String rawNumber(Long value) {
        return value == null ? "" : Long.toString(value);
    }

    private static String rawDecimal(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    public record CsvExport(String seriesSlug, String content) {
    }

    @RegisterForReflection
    public record Page(
            List<Series> seriesOptions,
            String seriesSlug,
            String zoneId,
            int checkpointHours,
            String groupBy,
            boolean unequalGroupSizes,
            String interpretationNote,
            String derivedMetricsDisclosure,
            List<ComparisonCard> comparisonGroups,
            String chartSvg,
            List<RowView> rows) {
    }

    @RegisterForReflection
    public record ComparisonCard(
            String group,
            int count,
            String avgSavesPer1000,
            String avgLikesPer1000,
            String avgCommentsPer1000,
            String avgRepostsPer1000,
            String avgProfileVisitsPer1000,
            String avgFollowsPer1000,
            String avgLinkClicksPer1000) {
    }

    @RegisterForReflection
    public record RowView(
            UUID publicationId,
            String post,
            String network,
            String format,
            String postedAtLocal,
            String linkedinFormat,
            String impressions,
            String likes,
            String comments,
            String reposts,
            String saves,
            String profileVisits,
            String follows,
            String linkClicks,
            String videoViews,
            String avgWatchSeconds,
            String savesPer1000,
            String notes,
            boolean manual,
            String rawImpressions,
            String rawLikes,
            String rawComments,
            String rawReposts,
            String rawSaves,
            String rawProfileVisits,
            String rawFollows,
            String rawLinkClicks,
            String rawVideoViews,
            String rawAvgWatchSeconds,
            String rawNotes) {
    }
}
