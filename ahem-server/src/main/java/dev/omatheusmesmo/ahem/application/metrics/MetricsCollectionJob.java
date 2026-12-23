package dev.omatheusmesmo.ahem.application.metrics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.MetricsPort;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricSource;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import io.quarkus.arc.All;
import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import io.smallrye.common.annotation.RunOnVirtualThread;

/**
 * Periodically collects metrics for published publications at configured checkpoints after publish.
 * Retryable failures are held in a bounded in-memory backoff table rather than stored as final
 * snapshots.
 */
@ApplicationScoped
public class MetricsCollectionJob {

    private static final Logger LOG = Logger.getLogger(MetricsCollectionJob.class);
    private static final int MAX_RETRY_ENTRIES = 10_000;

    private final OwnerScope ownerScope;

    private final PublicationRepository publications;
    private final MetricSnapshotRepository snapshots;
    private final List<MetricsPort> ports;
    private final ManualTasks manualTasks;
    private final MetricsConfig config;
    private final Clock clock;
    private final Map<RetryKey, RetryState> retryStates = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<RetryKey, RetryState> eldest) {
                    return size() > MAX_RETRY_ENTRIES;
                }
            });

    public MetricsCollectionJob(
            PublicationRepository publications,
            MetricSnapshotRepository snapshots,
            @All List<MetricsPort> ports,
            ManualTasks manualTasks,
            MetricsConfig config,
            Clock clock,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.publications = publications;
        this.snapshots = snapshots;
        this.ports = List.copyOf(ports);
        this.manualTasks = manualTasks;
        this.config = config;
        this.clock = clock;
    }

    @Scheduled(every = "{ahem.metrics.poll-interval}", concurrentExecution = ConcurrentExecution.SKIP, skipExecutionIf = Scheduled.ApplicationNotRunning.class)
    @RunOnVirtualThread
    void poll() {
        LogFields.job("metrics").run(this::collectDue);
    }

    public int collectDue() {
        Instant now = clock.instant();
        int saved = 0;
        for (int checkpointHours : checkpointsHours()) {
            Instant cutoff = now.minus(Duration.ofHours(checkpointHours));
            List<Publication> due = publications.findPublishedDueForCheckpointAcrossOwners(
                    checkpointHours, cutoff, config.batchSize());
            for (Publication publication : due) {
                RetryKey key = new RetryKey(publication.id(), checkpointHours);
                RetryState pending = retryStates.get(key);
                if (pending != null && now.isBefore(pending.nextAttemptAt())) {
                    continue;
                }
                if (ownerScope.actingAs(publication.ownerId(),
                        () -> collectSafely(publication, checkpointHours, now, key))) {
                    saved++;
                }
            }
        }
        return saved;
    }

    public MetricSnapshot collectNow(Publication publication) {
        Instant now = clock.instant();
        int hoursAfterPublish = publication.publishedAt() == null
                ? mainCheckpointHours()
                : (int) Math.max(0L, Duration.between(publication.publishedAt(), now).toHours());
        CollectOutcome outcome = invokePort(publication);
        return switch (outcome) {
            case CollectOutcome.Saved saved -> {
                MetricSnapshot stored = snapshots.save(publication.ownerId(), new MetricSnapshot(
                        UUID.randomUUID(),
                        publication.id(),
                        now,
                        hoursAfterPublish,
                        saved.values(),
                        saved.source(),
                        saved.note()));
                syncLinkedInManualTask(publication, saved.source(), true);
                yield stored;
            }
            case CollectOutcome.Retry retry -> throw new MetricsRetryableException(retry.reason(), retry.retryAfter());
        };
    }

    public int mainCheckpointHours() {
        return toHours(config.collectAfter(), "ahem.metrics.collect-after");
    }

    public List<Integer> checkpointsHours() {
        TreeSet<Integer> hours = new TreeSet<>();
        hours.add(mainCheckpointHours());
        config.extraCheckpoints().ifPresent(extras -> {
            for (Duration extra : extras) {
                hours.add(toHours(extra, "ahem.metrics.extra-checkpoints"));
            }
        });
        return new ArrayList<>(hours);
    }

    public void resetRetryState() {
        retryStates.clear();
    }

    private boolean collectSafely(Publication publication, int checkpointHours, Instant now, RetryKey key) {
        try {
            return collectCheckpoint(publication, checkpointHours, now, key);
        } catch (RuntimeException failure) {
            scheduleRetry(key, now, null, "Could not store the metrics: " + failure.getClass().getSimpleName());
            return false;
        }
    }

    private boolean collectCheckpoint(Publication publication, int checkpointHours, Instant now, RetryKey key) {
        CollectOutcome outcome = invokePort(publication);
        return switch (outcome) {
            case CollectOutcome.Saved saved -> {
                snapshots.save(publication.ownerId(), new MetricSnapshot(
                        UUID.randomUUID(),
                        publication.id(),
                        now,
                        checkpointHours,
                        saved.values(),
                        saved.source(),
                        saved.note()));
                LogFields.event("metrics.collected")
                        .and(LogField.PUBLICATION_ID, publication.id())
                        .and(LogField.ACCOUNT_ID, publication.accountId())
                        .and(LogField.NETWORK, publication.network())
                        .and(LogField.CHECKPOINT_HOURS, checkpointHours)
                        .and(LogField.OUTCOME, saved.source())
                        .log(LOG, Level.INFO, "metrics collected");
                syncLinkedInManualTask(publication, saved.source(), checkpointHours == mainCheckpointHours());
                retryStates.remove(key);
                yield true;
            }
            case CollectOutcome.Retry retry -> {
                scheduleRetry(key, now, retry.retryAfter(), retry.reason());
                yield false;
            }
        };
    }

    private CollectOutcome invokePort(Publication publication) {
        MetricsPort port = findPort(publication);
        if (port == null) {
            String note = "No metrics adapter configured for "
                    + NetworkClientSettings.slug(publication.network())
                    + " / " + publication.format().name();
            return new CollectOutcome.Saved(MetricValues.empty(), MetricSource.UNAVAILABLE, note);
        }
        try {
            CollectResult result = port.collect(publication);
            return switch (result) {
                case CollectResult.Collected collected -> new CollectOutcome.Saved(
                        collected.values(), MetricSource.API, collected.note());
                case CollectResult.Unavailable unavailable -> new CollectOutcome.Saved(
                        MetricValues.empty(), MetricSource.UNAVAILABLE, unavailable.reason());
                case CollectResult.Retryable retryable -> new CollectOutcome.Retry(
                        retryable.reason(), retryable.retryAfter());
            };
        } catch (RuntimeException failure) {
            return new CollectOutcome.Retry("Metrics adapter error: " + failure.getClass().getSimpleName(), null);
        }
    }

    private void scheduleRetry(RetryKey key, Instant now, Duration explicitRetryAfter, String reason) {
        int attempts = 1;
        RetryState previous = retryStates.get(key);
        if (previous != null) {
            attempts = previous.attempts() + 1;
        }
        Duration delay = computeBackoff(attempts, explicitRetryAfter);
        Instant nextAttemptAt = now.plus(delay);
        retryStates.put(key, new RetryState(attempts, nextAttemptAt));
        LogFields.event("metrics.retry")
                .and(LogField.PUBLICATION_ID, key.publicationId())
                .and(LogField.CHECKPOINT_HOURS, key.checkpointHours())
                .and(LogField.ATTEMPT, attempts)
                .and(LogField.NEXT_ATTEMPT_AT, nextAttemptAt)
                .and(LogField.REASON, LogText.freeText(reason))
                .log(LOG, Level.WARN, "metrics not collected");
    }

    private Duration computeBackoff(int attempts, Duration explicitRetryAfter) {
        if (explicitRetryAfter != null && !explicitRetryAfter.isNegative() && !explicitRetryAfter.isZero()) {
            return explicitRetryAfter;
        }
        Duration base = config.retryBaseBackoff();
        Duration max = config.retryMaxBackoff();
        int shift = Math.min(Math.max(attempts - 1, 0), 20);
        Duration scaled;
        try {
            scaled = base.multipliedBy(1L << shift);
        } catch (ArithmeticException overflow) {
            return max;
        }
        return scaled.compareTo(max) > 0 ? max : scaled;
    }

    private void syncLinkedInManualTask(Publication publication, MetricSource source, boolean openOnUnavailable) {
        if (publication.network() != Network.LINKEDIN) {
            return;
        }
        if (source == MetricSource.API) {
            manualTasks.closeOpenLinkedInMetrics(publication.ownerId(), publication.id());
            return;
        }
        if (source == MetricSource.UNAVAILABLE && openOnUnavailable && !hasManualSnapshot(publication)) {
            manualTasks.openLinkedInMetrics(publication.ownerId(), publication.id(), publication.postLink());
        }
    }

    private boolean hasManualSnapshot(Publication publication) {
        return snapshots.findByPublication(publication.ownerId(), publication.id()).stream()
                .anyMatch(snapshot -> snapshot.source() == MetricSource.MANUAL);
    }

    private MetricsPort findPort(Publication publication) {
        for (MetricsPort port : ports) {
            if (port.network() == publication.network() && port.formats().contains(publication.format())) {
                return port;
            }
        }
        return null;
    }

    private static int toHours(Duration duration, String key) {
        long hours = duration.toHours();
        if (hours <= 0 || !Duration.ofHours(hours).equals(duration)) {
            throw new DomainException(key + " must be a positive whole number of hours");
        }
        return Math.toIntExact(hours);
    }

    private record RetryKey(UUID publicationId, int checkpointHours) {
    }

    private record RetryState(int attempts, Instant nextAttemptAt) {
    }

    private sealed interface CollectOutcome permits CollectOutcome.Saved, CollectOutcome.Retry {
        record Saved(MetricValues values, MetricSource source, String note) implements CollectOutcome {
        }

        record Retry(String reason, Duration retryAfter) implements CollectOutcome {
        }
    }
}
