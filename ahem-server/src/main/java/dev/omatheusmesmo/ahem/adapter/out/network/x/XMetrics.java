package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.MediaMetricsData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.MediaViewMetrics;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetLookupError;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetMetricsData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetPrivateMetrics;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetPublicMetrics;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetsLookupResponse;
import dev.omatheusmesmo.ahem.application.network.x.XBudgetGuard;
import dev.omatheusmesmo.ahem.application.network.x.XCostEstimator;
import dev.omatheusmesmo.ahem.application.port.MetricsPort;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.XReadCostRepository;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;

@ApplicationScoped
@Priority(0)
public class XMetrics implements MetricsPort {

    static final Duration NON_PUBLIC_METRICS_WINDOW = Duration.ofDays(30);
    private static final String FULL_TWEET_FIELDS = "public_metrics,non_public_metrics,organic_metrics";
    private static final String PUBLIC_TWEET_FIELDS = "public_metrics";
    private static final String MEDIA_EXPANSIONS = "attachments.media_keys";
    private static final String FULL_MEDIA_FIELDS = "public_metrics,organic_metrics";
    private static final String PUBLIC_MEDIA_FIELDS = "public_metrics";
    private static final int MAX_IDS_PER_REQUEST = 100;
    private static final String PUBLIC_ONLY_NOTE = "Outside 30-day X non_public_metrics window; collected public_metrics only.";

    private final XPublishingApiClient api;
    private final PublishingAuth auth;
    private final XApiResponseHandler errors;
    private final PublicationStepRepository steps;
    private final XCostEstimator costEstimator;
    private final XBudgetGuard budgetGuard;
    private final XReadCostRepository readCosts;
    private final Clock clock;

    XMetrics(
            @RestClient XPublishingApiClient api,
            PublishingAuth auth,
            XApiResponseHandler errors,
            PublicationStepRepository steps,
            XCostEstimator costEstimator,
            XBudgetGuard budgetGuard,
            XReadCostRepository readCosts,
            Clock clock) {
        this.api = api;
        this.auth = auth;
        this.errors = errors;
        this.steps = steps;
        this.costEstimator = costEstimator;
        this.budgetGuard = budgetGuard;
        this.readCosts = readCosts;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.X;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.X_THREAD);
    }

    @Override
    public CollectResult collect(Publication publication) {
        List<String> threadIds = resolveThreadIds(publication);
        if (threadIds.isEmpty()) {
            return new CollectResult.Unavailable("Publication has no X post id");
        }
        List<String> requestIds = threadIds.size() > MAX_IDS_PER_REQUEST
                ? threadIds.subList(0, MAX_IDS_PER_REQUEST)
                : threadIds;

        BigDecimal estimatedCost = costEstimator.estimateRead(requestIds.size());
        Optional<String> budgetExceeded = budgetGuard.budgetExceededReasonForRead(publication.ownerId(), estimatedCost);
        if (budgetExceeded.isPresent()) {
            return new CollectResult.Unavailable(budgetExceeded.get());
        }

        boolean includeNonPublic = isWithinNonPublicWindow(publication);
        String tweetFields = includeNonPublic ? FULL_TWEET_FIELDS : PUBLIC_TWEET_FIELDS;
        String mediaFields = includeNonPublic ? FULL_MEDIA_FIELDS : PUBLIC_MEDIA_FIELDS;
        String joinedIds = String.join(",", requestIds);

        TweetsLookupResponse response;
        try {
            response = auth.call(publication.accountId(),
                    authorization -> api.lookupTweets(authorization, joinedIds, tweetFields, MEDIA_EXPANSIONS,
                            mediaFields));
        } catch (WebApplicationException failure) {
            return errors.toCollectResult(failure);
        } catch (IllegalStateException missingCredential) {
            return new CollectResult.Unavailable(missingCredential.getMessage());
        }

        List<TweetMetricsData> tweets = response == null || response.data() == null ? List.of() : response.data();
        if (!tweets.isEmpty()) {
            BigDecimal actualCost = costEstimator.estimateRead(tweets.size());
            readCosts.record(publication.accountId(), publication.id(), tweets.size(), actualCost, clock.instant());
        }

        String firstPostId = requestIds.getFirst();
        Map<String, TweetMetricsData> byId = new LinkedHashMap<>();
        for (TweetMetricsData tweet : tweets) {
            if (tweet != null && tweet.id() != null) {
                byId.put(tweet.id(), tweet);
            }
        }
        TweetMetricsData firstPost = byId.get(firstPostId);
        if (firstPost == null) {
            return new CollectResult.Unavailable(missingTweetReason(firstPostId, response));
        }

        MetricValues values = mapThreadMetrics(firstPost, byId, requestIds, response, includeNonPublic);
        return new CollectResult.Collected(values, includeNonPublic ? null : PUBLIC_ONLY_NOTE);
    }

    private List<String> resolveThreadIds(Publication publication) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        List<IndexedPostId> stepIds = new ArrayList<>();
        for (PublicationStep step : steps.findByPublication(publication.ownerId(), publication.id())) {
            if (step.status() != PublicationStepStatus.DONE || step.externalRef() == null
                    || step.externalRef().isBlank()) {
                continue;
            }
            Optional<XStepAction> action = XStepAction.parse(step.action());
            if (action.isPresent() && action.get().kind() == XStepAction.Kind.CREATE_POST) {
                stepIds.add(new IndexedPostId(action.get().itemPosition(), step.externalRef().trim()));
            }
        }
        stepIds.sort(Comparator.comparingInt(IndexedPostId::position));
        if (publication.externalId() != null && !publication.externalId().isBlank()) {
            ids.add(publication.externalId().trim());
        }
        for (IndexedPostId entry : stepIds) {
            ids.add(entry.tweetId());
        }
        return List.copyOf(ids);
    }

    private boolean isWithinNonPublicWindow(Publication publication) {
        if (publication.publishedAt() == null) {
            return false;
        }
        return !clock.instant().isAfter(publication.publishedAt().plus(NON_PUBLIC_METRICS_WINDOW));
    }

    private static MetricValues mapThreadMetrics(
            TweetMetricsData firstPost,
            Map<String, TweetMetricsData> byId,
            List<String> threadIds,
            TweetsLookupResponse response,
            boolean includeNonPublic) {
        TweetPublicMetrics pub = firstPost.publicMetrics();
        TweetPrivateMetrics nonPub = includeNonPublic ? firstPost.nonPublicMetrics() : null;
        TweetPrivateMetrics organic = includeNonPublic ? firstPost.organicMetrics() : null;

        Long impressions = firstNonNull(
                nonPub == null ? null : nonPub.impressionCount(),
                organic == null ? null : organic.impressionCount(),
                pub == null ? null : pub.impressionCount());
        Long likes = firstNonNull(
                pub == null ? null : pub.likeCount(),
                organic == null ? null : organic.likeCount());
        Long comments = firstNonNull(
                pub == null ? null : pub.replyCount(),
                organic == null ? null : organic.replyCount());
        Long reposts = sumNullable(
                pub == null ? null : pub.retweetCount(),
                pub == null ? null : pub.quoteCount());
        Long saves = pub == null ? null : pub.bookmarkCount();
        Long profileVisits = firstNonNull(
                nonPub == null ? null : nonPub.userProfileClicks(),
                organic == null ? null : organic.userProfileClicks());
        Long linkClicks = includeNonPublic ? sumLinkClicks(byId, threadIds) : null;
        Long videoViews = sumVideoViews(firstPost, response, includeNonPublic);

        return new MetricValues(impressions, likes, comments, reposts, saves, profileVisits, null, linkClicks,
                videoViews, null);
    }

    private static Long sumLinkClicks(Map<String, TweetMetricsData> byId, List<String> threadIds) {
        long total = 0L;
        boolean foundAny = false;
        for (String id : threadIds) {
            TweetMetricsData tweet = byId.get(id);
            if (tweet == null) {
                continue;
            }
            Long clicks = firstNonNull(
                    tweet.nonPublicMetrics() == null ? null : tweet.nonPublicMetrics().urlLinkClicks(),
                    tweet.organicMetrics() == null ? null : tweet.organicMetrics().urlLinkClicks());
            if (clicks != null) {
                total += clicks;
                foundAny = true;
            }
        }
        return foundAny ? total : null;
    }

    private static Long sumVideoViews(
            TweetMetricsData firstPost,
            TweetsLookupResponse response,
            boolean includeNonPublic) {
        if (firstPost.attachments() == null || firstPost.attachments().mediaKeys() == null
                || firstPost.attachments().mediaKeys().isEmpty()) {
            return null;
        }
        if (response == null || response.includes() == null || response.includes().media() == null) {
            return null;
        }
        Map<String, MediaMetricsData> mediaByKey = new LinkedHashMap<>();
        for (MediaMetricsData media : response.includes().media()) {
            if (media != null && media.mediaKey() != null) {
                mediaByKey.put(media.mediaKey(), media);
            }
        }
        long total = 0L;
        boolean foundAny = false;
        for (String key : firstPost.attachments().mediaKeys()) {
            MediaMetricsData media = mediaByKey.get(key);
            if (media == null) {
                continue;
            }
            MediaViewMetrics pub = media.publicMetrics();
            MediaViewMetrics organic = includeNonPublic ? media.organicMetrics() : null;
            Long views = firstNonNull(
                    pub == null ? null : pub.viewCount(),
                    organic == null ? null : organic.viewCount());
            if (views != null) {
                total += views;
                foundAny = true;
            }
        }
        return foundAny ? total : null;
    }

    private static String missingTweetReason(String firstPostId, TweetsLookupResponse response) {
        if (response != null && response.errors() != null && !response.errors().isEmpty()) {
            TweetLookupError error = response.errors().getFirst();
            if (error.detail() != null && !error.detail().isBlank()) {
                return error.detail();
            }
            if (error.title() != null && !error.title().isBlank()) {
                return error.title();
            }
        }
        return "X post " + firstPostId + " not found or unavailable";
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static Long sumNullable(Long first, Long second) {
        if (first == null && second == null) {
            return null;
        }
        return (first == null ? 0L : first) + (second == null ? 0L : second);
    }

    private record IndexedPostId(int position, String tweetId) {
    }
}
