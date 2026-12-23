package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.InsightEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.InsightsResponse;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.AccountTokenRefresher;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MetricsPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.hyperfoil.tools.jjq.value.JqValue;

/**
 * Collects Instagram insights for published carousels and Reels via {@code GET /{media-id}/insights}.
 * Meta replaced {@code impressions} with {@code views}, so {@code views} is mapped to
 * {@code impressions} (and also {@code videoViews} for Reels) with a snapshot note documenting the
 * definition change.
 */
@ApplicationScoped
@Priority(0)
public class InstagramMetrics implements MetricsPort {

    static final String VIEWS_MAPPING_NOTE = "Instagram views are mapped to impressions (Meta replaced impressions with views).";

    private static final Logger LOG = Logger.getLogger(InstagramMetrics.class);
    private static final BigDecimal MILLIS_PER_SECOND = BigDecimal.valueOf(1000);
    private static final int WATCH_SECONDS_SCALE = 2;

    private final InstagramGraphApiClient graphApi;
    private final InstagramGraphApiResponseHandler errors;
    private final InstagramNetworkConfig config;
    private final CredentialVault vault;
    private final SocialAccountRepository accounts;
    private final AccountService accountService;
    private final AccountTokenRefresher refresher;
    private final Clock clock;

    InstagramMetrics(
            @RestClient InstagramGraphApiClient graphApi,
            InstagramGraphApiResponseHandler errors,
            InstagramNetworkConfig config,
            CredentialVault vault,
            SocialAccountRepository accounts,
            AccountService accountService,
            AccountTokenRefresher refresher,
            Clock clock) {
        this.graphApi = graphApi;
        this.errors = errors;
        this.config = config;
        this.vault = vault;
        this.accounts = accounts;
        this.accountService = accountService;
        this.refresher = refresher;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.INSTAGRAM;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.INSTAGRAM_CAROUSEL, PublicationFormat.INSTAGRAM_REEL,
                PublicationFormat.INSTAGRAM_IMAGE);
    }

    @Override
    public CollectResult collect(Publication publication) {
        if (publication.network() != Network.INSTAGRAM || !formats().contains(publication.format())) {
            return new CollectResult.Unavailable("Instagram metrics adapter received an incompatible publication");
        }
        String externalId = publication.externalId();
        if (externalId == null || externalId.isBlank()) {
            return new CollectResult.Unavailable("Publication has no Instagram media id");
        }
        String mediaId = externalId.trim();

        SocialAccount account = accounts.findById(publication.ownerId(), publication.accountId()).orElse(null);
        if (account == null) {
            return new CollectResult.Unavailable("Instagram account not found");
        }
        if (account.status() == AccountStatus.NEEDS_REAUTH) {
            return new CollectResult.Retryable("Instagram account needs reauthentication; reconnect the account");
        }
        Credential credential = vault.read(account.id(), CredentialKind.ACCESS_TOKEN).orElse(null);
        if (credential == null
                || (credential.expiresAt() != null && !clock.instant().isBefore(credential.expiresAt()))) {
            accountService.markNeedsReauth(account.id());
            return new CollectResult.Retryable(
                    "Instagram access token is missing or expired; reconnect the account");
        }

        List<String> requestedMetrics = configuredMetrics(publication.format());
        if (requestedMetrics.isEmpty()) {
            return new CollectResult.Unavailable(
                    "No Instagram insights metrics configured for " + publication.format().name());
        }

        return fetchInsights(publication, mediaId, requestedMetrics, credential.secret());
    }

    private CollectResult fetchInsights(
            Publication publication,
            String mediaId,
            List<String> requestedMetrics,
            Secret accessToken) {
        InsightsResponse response;
        String droppedMetric = null;
        try {
            response = graphApi.insights(
                    config.apiVersion(),
                    mediaId,
                    String.join(",", requestedMetrics),
                    accessToken.reveal());
        } catch (WebApplicationException failure) {
            InstagramGraphApiResponseHandler.Failure inspected = errors.inspect(failure);
            Optional<String> rejected = inspected.rejectedMetric(requestedMetrics);
            if (rejected.isEmpty() || requestedMetrics.size() <= 1) {
                return handleApiFailure(publication.accountId(), accessToken, inspected);
            }
            droppedMetric = rejected.get();
            List<String> reducedMetrics = removeMetric(requestedMetrics, droppedMetric);
            LOG.warnf("Instagram insights rejected metric '%s' for publication %s (media %s); retrying once without it",
                    droppedMetric, publication.id(), mediaId);
            try {
                response = graphApi.insights(
                        config.apiVersion(),
                        mediaId,
                        String.join(",", reducedMetrics),
                        accessToken.reveal());
            } catch (WebApplicationException retryFailure) {
                return handleApiFailure(publication.accountId(), accessToken, errors.inspect(retryFailure));
            } catch (RuntimeException retryFailure) {
                return new CollectResult.Retryable("Instagram Graph API insights request failed");
            }
        } catch (RuntimeException failure) {
            return new CollectResult.Retryable("Instagram Graph API insights request failed");
        }

        return mapResponse(publication.format(), response, droppedMetric);
    }

    private CollectResult handleApiFailure(UUID accountId, Secret used,
            InstagramGraphApiResponseHandler.Failure failure) {
        if (failure.isTokenError()) {
            refresher.markRefused(accountId, used);
        }
        return errors.toCollectResult(failure);
    }

    private List<String> configuredMetrics(PublicationFormat format) {
        String raw = format == PublicationFormat.INSTAGRAM_REEL
                ? config.insights().reelMetrics()
                : config.insights().carouselMetrics();
        return parseMetricNames(raw);
    }

    static List<String> parseMetricNames(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> metrics = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                metrics.add(trimmed);
            }
        }
        return List.copyOf(metrics);
    }

    static CollectResult.Collected mapResponse(
            PublicationFormat format,
            InsightsResponse response,
            String droppedMetric) {
        Map<String, JqValue> byName = new LinkedHashMap<>();
        if (response != null && response.data() != null) {
            for (InsightEntry entry : response.data()) {
                if (entry == null || entry.name() == null || entry.name().isBlank()) {
                    continue;
                }
                JqValue value = entry.resolvedValue();
                if (value != null && !value.isNull()) {
                    byName.put(entry.name().trim().toLowerCase(Locale.ROOT), value);
                }
            }
        }

        Long views = parseNonNegativeLong(byName.get("views"));
        Long likes = parseNonNegativeLong(byName.get("likes"));
        Long comments = parseNonNegativeLong(byName.get("comments"));
        Long reposts = parseNonNegativeLong(byName.get("shares"));
        Long saves = parseNonNegativeLong(byName.get("saved"));
        Long profileVisits = parseNonNegativeLong(byName.get("profile_visits"));
        Long follows = parseNonNegativeLong(byName.get("follows"));
        boolean isReel = format == PublicationFormat.INSTAGRAM_REEL;
        Long videoViews = isReel ? views : null;
        BigDecimal avgWatchSeconds = isReel ? parseMillisToSeconds(byName.get("ig_reels_avg_watch_time")) : null;

        MetricValues values = new MetricValues(
                views,
                likes,
                comments,
                reposts,
                saves,
                profileVisits,
                follows,
                null,
                videoViews,
                avgWatchSeconds);

        List<String> noteParts = new ArrayList<>();
        if (views != null) {
            noteParts.add(VIEWS_MAPPING_NOTE);
        }
        if (droppedMetric != null && !droppedMetric.isBlank()) {
            noteParts.add("Dropped unsupported Instagram metric: " + droppedMetric + ".");
        }
        String note = noteParts.isEmpty() ? null : String.join(" ", noteParts);
        return new CollectResult.Collected(values, note);
    }

    private static List<String> removeMetric(List<String> metrics, String dropped) {
        List<String> remaining = new ArrayList<>(metrics.size() - 1);
        for (String metric : metrics) {
            if (!metric.equalsIgnoreCase(dropped)) {
                remaining.add(metric);
            }
        }
        return List.copyOf(remaining);
    }

    private static Long parseNonNegativeLong(JqValue value) {
        BigDecimal parsed = parseNonNegativeDecimal(value);
        if (parsed == null) {
            return null;
        }
        try {
            return parsed.setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException overflow) {
            return null;
        }
    }

    private static BigDecimal parseMillisToSeconds(JqValue value) {
        BigDecimal millis = parseNonNegativeDecimal(value);
        if (millis == null) {
            return null;
        }
        return millis.divide(MILLIS_PER_SECOND, WATCH_SECONDS_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal parseNonNegativeDecimal(JqValue value) {
        if (value == null || value.isNull() || value.isObject() || value.isArray()) {
            return null;
        }
        String text = value.asText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            BigDecimal parsed = new BigDecimal(text.trim());
            return parsed.signum() < 0 ? null : parsed;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
