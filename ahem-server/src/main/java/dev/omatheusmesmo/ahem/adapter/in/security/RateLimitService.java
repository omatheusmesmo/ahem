package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BandwidthBuilder;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConfigurationBuilder;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.EstimationProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.quarkiverse.bucket4j.runtime.RateLimiterRuntimeConfig;
import io.quarkiverse.bucket4j.runtime.RateLimiterRuntimeConfig.Limit;

/**
 * Consumes the buckets configured under {@code quarkus.rate-limiter.buckets} from the filters, which run
 * before the REST layer. Per-address buckets live in the bounded {@link ProxyManager} that the extension
 * produces, so the filters and the annotations share one Caffeine cache. The instance-wide buckets are kept
 * in memory instead: they are few and fixed, and an eviction would reset the whole-instance limit.
 */
@ApplicationScoped
public class RateLimitService {

    static final String AUDIT_BUCKET = "rate-limit-audit";
    static final String AUDIT_INSTANCE_BUCKET = "rate-limit-audit-instance";
    static final String AUDIT_SUMMARY_BUCKET = "rate-limit-audit-summary";
    static final String AUDIT_CAP_TARGET = "rate-limit-audit-cap";
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final ProxyManager<String> proxyManager;
    private final RateLimiterRuntimeConfig config;
    private final AuditService audit;
    private final Map<String, Bucket> instanceBuckets = new ConcurrentHashMap<>();

    @Inject
    RateLimitService(ProxyManager<String> proxyManager, RateLimiterRuntimeConfig config, AuditService audit) {
        this.proxyManager = proxyManager;
        this.config = config;
        this.audit = audit;
    }

    public boolean enabled() {
        return config.enabled();
    }

    /**
     * Takes one token from the bucket of the key.
     *
     * @return seconds to wait before retrying, or zero when the request may proceed
     */
    public long consume(String bucket, String key) {
        if (!enabled()) {
            return 0L;
        }
        ConsumptionProbe probe = bucket(bucket, key).tryConsumeAndReturnRemaining(1);
        return probe.isConsumed() ? 0L : retryAfterSeconds(probe.getNanosToWaitForRefill());
    }

    /**
     * Reads the bucket without taking a token.
     *
     * @return seconds until a token is available, or zero when one is available now
     */
    public long waitIfExhausted(String bucket, String key) {
        if (!enabled()) {
            return 0L;
        }
        EstimationProbe probe = bucket(bucket, key).estimateAbilityToConsume(1);
        return probe.canBeConsumed() ? 0L : retryAfterSeconds(probe.getNanosToWaitForRefill());
    }

    /**
     * Writes one {@code RATE_LIMITED} audit event per bucket and client prefix per audit window, so that
     * repeated refusals cannot flood the audit log. The prefix is the IPv6 /64 or the IPv4 address.
     */
    public void auditRefusal(String bucket, String actorType, String clientAddress) {
        auditRefusal(bucket, "anonymous", actorType, clientAddress);
    }

    public void auditRefusal(String bucket, String actor, String actorType, String clientAddress) {
        RefusalAudit decision = claimAuditWindow(bucket, clientAddress);
        if (decision != RefusalAudit.NONE) {
            recordRefusal(decision, bucket, actor, actorType, clientAddress);
        }
    }

    /**
     * Decides what to write for one refusal. A refusal is written once per bucket and client prefix per audit
     * window, and at most {@code audit-instance-per-window} rows are written for the whole instance in a window.
     * Past that cap one summary row is written per window, so the flood stays visible without growing the table.
     * This only reads the in-memory store, so the filters may call it on the event loop.
     */
    public RefusalAudit claimAuditWindow(String bucket, String clientAddress) {
        if (!enabled()) {
            return RefusalAudit.NONE;
        }
        String windowKey = bucket + ":" + ClientAddressPrefixResolver.groupedKey(clientAddress);
        if (!bucket(AUDIT_BUCKET, windowKey).tryConsume(1)) {
            return RefusalAudit.NONE;
        }
        if (bucket(AUDIT_INSTANCE_BUCKET, RateLimitBuckets.INSTANCE_KEY).tryConsume(1)) {
            return RefusalAudit.RECORD;
        }
        return bucket(AUDIT_SUMMARY_BUCKET, RateLimitBuckets.INSTANCE_KEY).tryConsume(1)
                ? RefusalAudit.SUMMARY
                : RefusalAudit.NONE;
    }

    /**
     * Writes the row chosen by {@link #claimAuditWindow(String, String)}. The write opens a transaction, so it
     * must run on a worker thread, never on the event loop.
     */
    public void recordRefusal(RefusalAudit decision, String bucket, String actor, String actorType,
            String clientAddress) {
        switch (decision) {
            case RECORD -> audit.record(actor, actorType, "RATE_LIMITED", bucket, "DENIED", clientAddress);
            case SUMMARY -> audit.record(actor, actorType, "RATE_LIMITED", AUDIT_CAP_TARGET, "DENIED", clientAddress);
            case NONE -> {
            }
        }
    }

    /**
     * What to write for one refusal: nothing, the refusal itself, or the once-per-window summary of a flood.
     */
    public enum RefusalAudit {
        NONE,
        RECORD,
        SUMMARY
    }

    private Bucket bucket(String name, String key) {
        if (RateLimitBuckets.INSTANCE_KEY.equals(key)) {
            return instanceBuckets.computeIfAbsent(name, this::instanceBucket);
        }
        return proxyManager.builder().build(name + ":" + key, () -> configuration(name));
    }

    private Bucket instanceBucket(String name) {
        var builder = Bucket.builder();
        for (Limit limit : bucketConfig(name).limits()) {
            builder.addLimit(bandwidth(limit));
        }
        return builder.build();
    }

    private BucketConfiguration configuration(String name) {
        ConfigurationBuilder builder = BucketConfiguration.builder();
        for (Limit limit : bucketConfig(name).limits()) {
            builder.addLimit(bandwidth(limit));
        }
        return builder.build();
    }

    private RateLimiterRuntimeConfig.Bucket bucketConfig(String name) {
        RateLimiterRuntimeConfig.Bucket bucketConfig = config.buckets().get(name);
        if (bucketConfig == null) {
            throw new IllegalStateException("missing limits config for rate-limit bucket " + name);
        }
        return bucketConfig;
    }

    private static Bandwidth bandwidth(Limit limit) {
        BandwidthBuilder.BandwidthBuilderRefillStage refill = Bandwidth.builder().capacity(limit.permittedUses());
        BandwidthBuilder.BandwidthBuilderBuildStage stage = limit.refillSpeed() == Limit.RefillSpeed.INTERVAL
                ? refill.refillIntervally(limit.permittedUses(), limit.period())
                : refill.refillGreedy(limit.permittedUses(), limit.period());
        if (limit.initialTokens().isPresent()) {
            stage = stage.initialTokens(limit.initialTokens().get());
        }
        return stage.build();
    }

    private static long retryAfterSeconds(long nanos) {
        return Math.max(1L, (nanos + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND);
    }
}
