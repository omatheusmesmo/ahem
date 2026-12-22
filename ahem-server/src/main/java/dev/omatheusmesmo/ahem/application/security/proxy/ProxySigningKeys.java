package dev.omatheusmesmo.ahem.application.security.proxy;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.ProxyKeySource;
import io.quarkus.virtual.threads.VirtualThreads;

/**
 * The signing keys of the issuer, held in memory. A refresh replaces the whole set, so a key the issuer stops
 * publishing is forgotten. At most one fetch runs at a time and fetches start at least
 * {@code min-refresh-interval} apart, so unknown key ids cannot cause a request storm. A failed fetch keeps the
 * previous keys, but only until they are {@code keys-hard-max-age} old: from then on there is no key at all, so a
 * key the issuer withdrew cannot stay trusted for as long as the downloads are made to fail.
 */
@ApplicationScoped
public class ProxySigningKeys {

    static final int MAX_KEYS = 16;
    private static final int MIN_MODULUS_BITS = 2048;
    private static final int MAX_MODULUS_BITS = 8192;
    private static final int MAX_EXPONENT_BITS = 32;
    private static final Logger LOG = Logger.getLogger(ProxySigningKeys.class);

    private final ProxyAssertionSettings settings;
    private final ProxyKeySource source;
    private final Clock clock;
    private final ExecutorService executor;

    private volatile Snapshot snapshot = new Snapshot(Map.of(), null);
    private CompletableFuture<Void> inFlight;
    private Instant lastAttempt;

    @Inject
    public ProxySigningKeys(ProxyAssertionSettings settings, ProxyKeySource source, Clock clock,
            @VirtualThreads ExecutorService executor) {
        this.settings = settings;
        this.source = source;
        this.clock = clock;
        this.executor = executor;
    }

    public boolean loaded() {
        return !trusted().isEmpty();
    }

    Optional<RSAPublicKey> find(String keyId) {
        return Optional.ofNullable(trusted().get(keyId));
    }

    private Map<String, RSAPublicKey> trusted() {
        Snapshot current = snapshot;
        Instant fetchedAt = current.fetchedAt();
        boolean outlived = fetchedAt != null
                && !clock.instant().isBefore(fetchedAt.plus(settings.keysHardMaxAge()));
        return outlived ? Map.of() : current.keys();
    }

    void refreshIfStale() {
        Instant fetchedAt = snapshot.fetchedAt();
        if (fetchedAt != null && !clock.instant().isBefore(fetchedAt.plus(settings.keysMaxAge()))) {
            refresh();
        }
    }

    /**
     * Starts a fetch, or joins the one in progress. The future completes when the keys are as fresh as they are
     * going to get: at once when the last fetch is too recent, and never with a failure.
     */
    public synchronized CompletableFuture<Void> refresh() {
        if (inFlight != null) {
            return inFlight;
        }
        Instant now = clock.instant();
        if (lastAttempt != null && now.isBefore(lastAttempt.plus(settings.minRefreshInterval()))) {
            return CompletableFuture.completedFuture(null);
        }
        lastAttempt = now;
        CompletableFuture<Void> fetching = new CompletableFuture<>();
        inFlight = fetching;
        executor.execute(() -> {
            try {
                fetch();
            } finally {
                finished();
                fetching.complete(null);
            }
        });
        return fetching;
    }

    private synchronized void finished() {
        inFlight = null;
    }

    private void fetch() {
        try {
            Map<String, RSAPublicKey> keys = usableKeys(source.fetch(settings.jwksUri(), settings.fetchTimeout()));
            if (keys.isEmpty()) {
                LOG.warn("The proxy assertion issuer published no usable RSA signing key");
                return;
            }
            snapshot = new Snapshot(Map.copyOf(keys), clock.instant());
        } catch (RuntimeException failure) {
            LOG.warnf("The proxy assertion signing keys could not be fetched (%s)",
                    failure.getClass().getSimpleName());
        }
    }

    private static Map<String, RSAPublicKey> usableKeys(List<ProxyKeySource.PublishedKey> published) {
        Map<String, RSAPublicKey> keys = new LinkedHashMap<>();
        for (ProxyKeySource.PublishedKey key : published) {
            if (keys.size() == MAX_KEYS) {
                break;
            }
            publicKey(key).ifPresent(usable -> keys.put(key.kid(), usable));
        }
        return keys;
    }

    private static Optional<RSAPublicKey> publicKey(ProxyKeySource.PublishedKey key) {
        if (key == null || key.kid() == null || key.kid().isBlank() || !"RSA".equals(key.kty())
                || (key.alg() != null && !"RS256".equals(key.alg()))
                || (key.use() != null && !"sig".equals(key.use()))
                || key.modulus() == null || key.exponent() == null) {
            return Optional.empty();
        }
        try {
            BigInteger modulus = unsigned(key.modulus());
            BigInteger exponent = unsigned(key.exponent());
            if (modulus.bitLength() < MIN_MODULUS_BITS || modulus.bitLength() > MAX_MODULUS_BITS
                    || exponent.bitLength() > MAX_EXPONENT_BITS) {
                return Optional.empty();
            }
            return Optional.of((RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(modulus, exponent)));
        } catch (GeneralSecurityException | IllegalArgumentException unusable) {
            return Optional.empty();
        }
    }

    private static BigInteger unsigned(String base64Url) {
        return new BigInteger(1, Base64.getUrlDecoder().decode(base64Url));
    }

    private record Snapshot(Map<String, RSAPublicKey> keys, Instant fetchedAt) {
    }
}
