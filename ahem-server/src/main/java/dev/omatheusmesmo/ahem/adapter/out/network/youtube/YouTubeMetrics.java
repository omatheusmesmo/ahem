package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeAnalyticsReportParser.AnalyticsReport;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoItem;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoStatistics;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideosListResponse;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeNetworkConfig;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.port.MetricsPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
@Priority(0)
public class YouTubeMetrics implements MetricsPort {

    private static final String VIDEO_PARTS = "statistics,status";
    private static final String ANALYTICS_IDS = "channel==MINE";
    private static final String ANALYTICS_METRICS = "views,averageViewDuration,likes,comments,shares,subscribersGained";
    private static final String IMPRESSIONS_NOTE = "Impressions are not exposed by the YouTube Data API or Analytics API for a single video.";
    private static final String NO_ANALYTICS_SCOPE_NOTE = "Impressions are not exposed by the YouTube Data API for a single video. "
            + "Scope yt-analytics.readonly was not granted; returned basic statistics only.";
    private static final String ANALYTICS_REJECTED_NOTE = "Impressions are not exposed by the YouTube Data API for a single video. "
            + "YouTube Analytics report was unavailable; returned basic statistics only.";

    private final YouTubeApiClient youtubeApi;
    private final YouTubeAnalyticsApiClient analyticsApi;
    private final PublishingAuth auth;
    private final YouTubeApiResponseHandler errors;
    private final YouTubeNetworkConfig youtubeConfig;
    private final YouTubeQuotaRepository quota;
    private final SocialAccountRepository accounts;
    private final Clock clock;

    YouTubeMetrics(
            @RestClient YouTubeApiClient youtubeApi,
            @RestClient YouTubeAnalyticsApiClient analyticsApi,
            PublishingAuth auth,
            YouTubeApiResponseHandler errors,
            YouTubeNetworkConfig youtubeConfig,
            YouTubeQuotaRepository quota,
            SocialAccountRepository accounts,
            Clock clock) {
        this.youtubeApi = youtubeApi;
        this.analyticsApi = analyticsApi;
        this.auth = auth;
        this.errors = errors;
        this.youtubeConfig = youtubeConfig;
        this.quota = quota;
        this.accounts = accounts;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.YOUTUBE;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.YOUTUBE_SHORT, PublicationFormat.YOUTUBE_VIDEO);
    }

    @Override
    public CollectResult collect(Publication publication) {
        String videoId = publication.externalId();
        if (videoId == null || videoId.isBlank()) {
            return new CollectResult.Unavailable("Publication has no YouTube video id");
        }
        String trimmedVideoId = videoId.trim();
        UUID accountId = publication.accountId();
        Instant now = clock.instant();

        VideosListResponse response;
        try {
            response = auth.call(accountId,
                    authorization -> youtubeApi.videos(authorization, VIDEO_PARTS, trimmedVideoId));
        } catch (WebApplicationException failure) {
            return errors.toCollectResult(failure);
        } catch (IllegalStateException missingCredential) {
            return new CollectResult.Unavailable(missingCredential.getMessage());
        }

        quota.recordUsage(accountId, YouTubeQuotaClock.quotaDate(now), YouTubeQuotaBucket.GENERAL,
                youtubeConfig.quota().videosListCost(), now);

        if (response == null || response.items() == null || response.items().isEmpty()) {
            return new CollectResult.Unavailable(
                    "YouTube video " + trimmedVideoId + " was deleted or is unavailable");
        }
        VideoItem item = response.items().getFirst();
        if (item == null) {
            return new CollectResult.Unavailable(
                    "YouTube video " + trimmedVideoId + " was deleted or is unavailable");
        }
        if (item.status() != null && "private".equalsIgnoreCase(item.status().privacyStatus())) {
            return new CollectResult.Unavailable(
                    "YouTube video " + trimmedVideoId + " is private; metrics are unavailable");
        }

        VideoStatistics stats = item.statistics();
        Long videoViews = parseNonNegativeLong(stats == null ? null : stats.viewCount());
        Long likes = parseNonNegativeLong(stats == null ? null : stats.likeCount());
        Long comments = parseNonNegativeLong(stats == null ? null : stats.commentCount());

        Optional<SocialAccount> account = accounts.findById(publication.ownerId(), accountId);
        if (account.isEmpty() || !account.get().hasScope(YouTubeOAuthProvider.ANALYTICS_SCOPE)) {
            MetricValues basic = new MetricValues(null, likes, comments, null, null, null, null, null, videoViews,
                    null);
            return new CollectResult.Collected(basic, NO_ANALYTICS_SCOPE_NOTE);
        }

        LocalDate endDate = now.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate startDate = publication.publishedAt() != null
                ? publication.publishedAt().atZone(ZoneOffset.UTC).toLocalDate()
                : endDate.minusDays(30);
        if (startDate.isAfter(endDate)) {
            startDate = endDate;
        }
        String start = startDate.toString();
        String end = endDate.toString();
        String filter = "video==" + trimmedVideoId;

        String rawReport;
        try {
            rawReport = auth.call(accountId,
                    authorization -> analyticsApi.reports(authorization, ANALYTICS_IDS, start, end,
                            ANALYTICS_METRICS, filter));
        } catch (WebApplicationException failure) {
            if (errors.isQuotaOrRateLimitOrServerError(failure)) {
                return errors.toCollectResult(failure);
            }
            MetricValues fallback = new MetricValues(null, likes, comments, null, null, null, null, null, videoViews,
                    null);
            return new CollectResult.Collected(fallback, ANALYTICS_REJECTED_NOTE);
        } catch (IllegalStateException missingCredential) {
            MetricValues fallback = new MetricValues(null, likes, comments, null, null, null, null, null, videoViews,
                    null);
            return new CollectResult.Collected(fallback, ANALYTICS_REJECTED_NOTE);
        }

        AnalyticsReport report;
        try {
            report = YouTubeAnalyticsReportParser.parse(rawReport);
        } catch (RuntimeException malformed) {
            MetricValues fallback = new MetricValues(null, likes, comments, null, null, null, null, null, videoViews,
                    null);
            return new CollectResult.Collected(fallback, ANALYTICS_REJECTED_NOTE);
        }

        Long mergedViews = videoViews != null ? videoViews : report.views();
        Long mergedLikes = likes != null ? likes : report.likes();
        Long mergedComments = comments != null ? comments : report.comments();
        BigDecimal avgWatchSeconds = report.averageViewDuration();
        MetricValues merged = new MetricValues(
                null,
                mergedLikes,
                mergedComments,
                report.shares(),
                null,
                null,
                report.subscribersGained(),
                null,
                mergedViews,
                avgWatchSeconds);
        return new CollectResult.Collected(merged, IMPRESSIONS_NOTE);
    }

    private static Long parseNonNegativeLong(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(raw.trim());
            return value < 0L ? null : value;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
