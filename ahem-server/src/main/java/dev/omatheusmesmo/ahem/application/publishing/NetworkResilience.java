package dev.omatheusmesmo.ahem.application.publishing;

import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.faulttolerance.exceptions.CircuitBreakerOpenException;
import org.eclipse.microprofile.faulttolerance.exceptions.TimeoutException;
import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefusedException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.smallrye.faulttolerance.CdiSpi;
import io.smallrye.faulttolerance.api.CircuitBreakerState;
import io.smallrye.faulttolerance.api.Guard;

/**
 * Applies per-network timeout and circuit breaker guards around outbound publishing steps.
 * Retries stay solely in the publishing engine so no step is retried by two mechanisms. Each user has their own
 * circuit breaker per network, so that the failing app or account of one user does not stop the others.
 *
 * <p>
 * The programmatic fault tolerance API loads {@link CdiSpi} through {@code ServiceLoader}. In the
 * native executable that happens at run time, which needs the reflection registration below.
 */
@RegisterForReflection(targets = CdiSpi.class)
@ApplicationScoped
public class NetworkResilience {

    private static final Logger LOG = Logger.getLogger(NetworkResilience.class);

    private static final int MAX_BREAKERS = 512;

    private final ResilienceConfig config;
    private final Map<BreakerKey, Breaker> breakers = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<BreakerKey, Breaker> eldest) {
            return size() > MAX_BREAKERS;
        }
    };
    private final Map<Network, Guard> standardTimeouts;
    private final Map<Network, Guard> uploadTimeouts;

    public NetworkResilience(ResilienceConfig config) {
        this.config = config;
        Map<Network, Guard> standard = new EnumMap<>(Network.class);
        Map<Network, Guard> uploads = new EnumMap<>(Network.class);
        long standardMillis = Math.max(1L, config.timeout().toMillis());
        long uploadMillis = Math.max(1L, config.uploadTimeout().toMillis());

        for (Network network : Network.values()) {
            String name = breakerName(network);
            standard.put(network, Guard.create()
                    .withDescription("timeout-" + name)
                    .withTimeout()
                    .duration(standardMillis, ChronoUnit.MILLIS)
                    .done()
                    .build());
            uploads.put(network, Guard.create()
                    .withDescription("upload-timeout-" + name)
                    .withTimeout()
                    .duration(uploadMillis, ChronoUnit.MILLIS)
                    .done()
                    .build());
        }
        this.standardTimeouts = Map.copyOf(standard);
        this.uploadTimeouts = Map.copyOf(uploads);
    }

    public StepResult execute(UUID ownerId, Network network, String action, Supplier<StepResult> invocation) {
        Guard circuitGuard = breaker(new BreakerKey(ownerId, network)).guard();
        Guard timeoutGuard = isUploadAction(action) ? uploadTimeouts.get(network) : standardTimeouts.get(network);
        try {
            return circuitGuard.get(() -> timeoutGuard.get(() -> {
                StepResult result = invocation.get();
                if (result instanceof StepResult.Retryable retryable) {
                    throw new RetryableSignalException(retryable);
                }
                return result;
            }, StepResult.class), StepResult.class);
        } catch (RetryableSignalException signal) {
            return signal.result();
        } catch (CircuitBreakerOpenException open) {
            return new StepResult.Retryable("Circuit breaker open for " + network, config.circuitBreakerDelay());
        } catch (TimeoutException timeout) {
            return new StepResult.Retryable("Provider call timed out for " + network);
        }
    }

    /** The worst state of the breakers of the network: open when it is open for any user. */
    public CircuitBreakerState circuitState(Network network) {
        synchronized (breakers) {
            CircuitBreakerState worst = CircuitBreakerState.CLOSED;
            for (Map.Entry<BreakerKey, Breaker> entry : breakers.entrySet()) {
                if (entry.getKey().network() != network) {
                    continue;
                }
                CircuitBreakerState state = entry.getValue().state().get();
                if (state == CircuitBreakerState.OPEN) {
                    return state;
                }
                if (state == CircuitBreakerState.HALF_OPEN) {
                    worst = state;
                }
            }
            return worst;
        }
    }

    public Map<Network, CircuitBreakerState> circuitStates() {
        Map<Network, CircuitBreakerState> states = new EnumMap<>(Network.class);
        for (Network network : Network.values()) {
            states.put(network, circuitState(network));
        }
        return Map.copyOf(states);
    }

    public void resetCircuitBreaker(Network network) {
        synchronized (breakers) {
            breakers.keySet().removeIf(key -> key.network() == network);
        }
    }

    public void resetAllCircuitBreakers() {
        synchronized (breakers) {
            breakers.clear();
        }
    }

    private Breaker breaker(BreakerKey key) {
        synchronized (breakers) {
            return breakers.computeIfAbsent(key, this::createBreaker);
        }
    }

    private Breaker createBreaker(BreakerKey key) {
        AtomicReference<CircuitBreakerState> state = new AtomicReference<>(CircuitBreakerState.CLOSED);
        Network network = key.network();
        Guard guard = Guard.create()
                .withDescription("circuit-" + breakerName(network))
                .withCircuitBreaker()
                .failOn(RuntimeException.class)
                .skipOn(List.of(ImageTranscodingUnavailableException.class, KeyProviderUnavailableException.class,
                        TokenRefusedException.class))
                .requestVolumeThreshold(Math.max(1, config.circuitBreakerRequestVolumeThreshold()))
                .failureRatio(config.circuitBreakerFailureRatio())
                .delay(Math.max(1L, config.circuitBreakerDelay().toMillis()), ChronoUnit.MILLIS)
                .successThreshold(Math.max(1, config.circuitBreakerSuccessThreshold()))
                .onStateChange(changed -> {
                    state.set(changed);
                    logStateChange(key, changed);
                })
                .done()
                .build();
        return new Breaker(guard, state);
    }

    private static void logStateChange(BreakerKey key, CircuitBreakerState state) {
        LogFields.event("circuit_breaker.changed")
                .and(LogField.OWNER_ID, key.ownerId())
                .and(LogField.NETWORK, key.network())
                .and(LogField.STATE, state)
                .log(LOG, state == CircuitBreakerState.CLOSED ? Level.INFO : Level.WARN, "circuit breaker changed");
    }

    public static String breakerName(Network network) {
        return "network-" + network.name().toLowerCase(Locale.ROOT);
    }

    static boolean isUploadAction(String action) {
        return action != null && action.toLowerCase(Locale.ROOT).contains("upload");
    }

    private record BreakerKey(UUID ownerId, Network network) {
    }

    private record Breaker(Guard guard, AtomicReference<CircuitBreakerState> state) {
    }

    private static final class RetryableSignalException extends RuntimeException {

        private final StepResult.Retryable result;

        RetryableSignalException(StepResult.Retryable result) {
            super(result.reason(), null, false, false);
            this.result = result;
        }

        StepResult.Retryable result() {
            return result;
        }
    }
}
