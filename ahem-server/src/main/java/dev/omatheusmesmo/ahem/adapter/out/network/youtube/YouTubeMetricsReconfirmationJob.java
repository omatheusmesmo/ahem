package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideosListResponse;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.metrics.MetricsConfig;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeNetworkConfig;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefreshDeferredException;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.CredentialDecryptionException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import io.smallrye.common.annotation.RunOnVirtualThread;

/**
 * Enforces YouTube Developer Policies Sec III.E.4 by reconfirming OAuth authorization and video
 * existence before retaining YouTube API snapshots beyond 30 days.
 */
@ApplicationScoped
public class YouTubeMetricsReconfirmationJob {

    static final Duration RETENTION_WINDOW = Duration.ofDays(30);
    private static final Logger LOG = Logger.getLogger(YouTubeMetricsReconfirmationJob.class);
    private static final String CHECK_PARTS = "status";

    private final MetricSnapshotRepository snapshots;
    private final PublicationRepository publications;
    private final YouTubeApiClient youtubeApi;
    private final PublishingAuth auth;
    private final YouTubeApiResponseHandler errors;
    private final YouTubeNetworkConfig youtubeConfig;
    private final YouTubeQuotaRepository quota;
    private final MetricsConfig metricsConfig;
    private final Clock clock;

    YouTubeMetricsReconfirmationJob(
            MetricSnapshotRepository snapshots,
            PublicationRepository publications,
            @RestClient YouTubeApiClient youtubeApi,
            PublishingAuth auth,
            YouTubeApiResponseHandler errors,
            YouTubeNetworkConfig youtubeConfig,
            YouTubeQuotaRepository quota,
            MetricsConfig metricsConfig,
            Clock clock) {
        this.snapshots = snapshots;
        this.publications = publications;
        this.youtubeApi = youtubeApi;
        this.auth = auth;
        this.errors = errors;
        this.youtubeConfig = youtubeConfig;
        this.quota = quota;
        this.metricsConfig = metricsConfig;
        this.clock = clock;
    }

    @Scheduled(every = "{ahem.metrics.reconfirmation-interval}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void poll() {
        LogFields.job("metrics-reconfirmation").run(this::reconfirmStaleSnapshots);
    }

    @AcrossOwners
    public ReconfirmationResult reconfirmStaleSnapshots() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(RETENTION_WINDOW);
        List<MetricSnapshot> stale = snapshots.findStaleApiSnapshotsByNetworkAcrossOwners(
                Network.YOUTUBE, cutoff, metricsConfig.batchSize());
        if (stale.isEmpty()) {
            return new ReconfirmationResult(0, 0);
        }

        Map<UUID, List<UUID>> snapshotIdsByPublication = new LinkedHashMap<>();
        for (MetricSnapshot snapshot : stale) {
            snapshotIdsByPublication.computeIfAbsent(snapshot.publicationId(), ignored -> new ArrayList<>())
                    .add(snapshot.id());
        }

        Set<UUID> purgedAccounts = new HashSet<>();
        int reconfirmed = 0;
        int purged = 0;

        for (Map.Entry<UUID, List<UUID>> entry : snapshotIdsByPublication.entrySet()) {
            UUID publicationId = entry.getKey();
            List<UUID> snapshotIds = entry.getValue();
            Optional<Publication> found = publications.findByIdAcrossOwners(publicationId);
            if (found.isEmpty() || found.get().externalId() == null || found.get().externalId().isBlank()) {
                purged += snapshots.deleteNonManualByPublicationAcrossOwners(publicationId);
                continue;
            }
            Publication publication = found.get();
            UUID accountId = publication.accountId();
            if (purgedAccounts.contains(accountId)) {
                continue;
            }

            String videoId = publication.externalId().trim();
            VideosListResponse response;
            try {
                response = auth.call(accountId,
                        authorization -> youtubeApi.videos(authorization, CHECK_PARTS, videoId));
            } catch (TokenRefreshDeferredException deferred) {
                LOG.warnf("Deferring YouTube snapshot reconfirmation for publication %s: token refresh did not complete",
                        publicationId);
                continue;
            } catch (OAuthProviderException | IllegalStateException revokedOrMissing) {
                LOG.warnf("Purging YouTube snapshots for account %s after failed reconfirmation: %s",
                        accountId, revokedOrMissing.getClass().getSimpleName());
                purged += snapshots.deleteNonManualByAccountAcrossOwners(accountId);
                purgedAccounts.add(accountId);
                continue;
            } catch (WebApplicationException failure) {
                if (errors.isAuthError(failure)) {
                    LOG.warnf("Purging YouTube snapshots for account %s after HTTP %d reconfirmation failure",
                            accountId, failure.getResponse().getStatus());
                    purged += snapshots.deleteNonManualByAccountAcrossOwners(accountId);
                    purgedAccounts.add(accountId);
                    continue;
                }
                if (errors.isQuotaOrRateLimitOrServerError(failure)) {
                    LOG.warnf("Deferring YouTube snapshot reconfirmation for publication %s after HTTP %d",
                            publicationId, failure.getResponse().getStatus());
                    continue;
                }
                int status = failure.getResponse().getStatus();
                if (status == 404 || status == 410) {
                    purged += snapshots.deleteNonManualByPublicationAcrossOwners(publicationId);
                } else {
                    LOG.warnf("Skipping YouTube snapshot reconfirmation for publication %s after HTTP %d",
                            publicationId, status);
                }
                continue;
            } catch (KeyProviderUnavailableException | CredentialDecryptionException unreadable) {
                LOG.warnf("Deferring YouTube snapshot reconfirmation for publication %s: the credentials of its "
                        + "account cannot be read (%s)", publicationId, unreadable.getClass().getSimpleName());
                continue;
            }

            quota.recordUsage(accountId, YouTubeQuotaClock.quotaDate(now), YouTubeQuotaBucket.GENERAL,
                    youtubeConfig.quota().videosListCost(), now);

            if (response == null || response.items() == null || response.items().isEmpty()) {
                purged += snapshots.deleteNonManualByPublicationAcrossOwners(publicationId);
                continue;
            }
            reconfirmed += snapshots.markReconfirmedAcrossOwners(snapshotIds, now);
        }

        return new ReconfirmationResult(reconfirmed, purged);
    }

    public record ReconfirmationResult(int reconfirmed, int purged) {
    }
}
