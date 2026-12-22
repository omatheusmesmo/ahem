package dev.omatheusmesmo.ahem.application.publishing;

import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.faulttolerance.exceptions.CircuitBreakerOpenException;
import org.eclipse.microprofile.faulttolerance.exceptions.TimeoutException;
import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.smallrye.faulttolerance.CdiSpi;
import io.smallrye.faulttolerance.api.CircuitBreakerMaintenance;
import io.smallrye.faulttolerance.api.CircuitBreakerState;
import io.smallrye.faulttolerance.api.Guard;

/**
 * Applies per-network timeout and circuit breaker guards around outbound publishing steps.
 * Retries stay solely in the publishing engine so no step is retried by two mechanisms.
 *
 * <p>
 * The programmatic fault tolerance API loads {@link CdiSpi} through {@code ServiceLoader}. In the
 * native executable that happens at run time, which needs the reflection registration below.
 */
@RegisterForReflection(targets = CdiSpi.class)
@ApplicationScoped
public class NetworkResilience {

    private static final Logger LOG = Logger.getLogger(NetworkResilience.class);

    private final ResilienceConfig config;
    private final Map<Network, Guard> circuitGuards;
    private final Map<Network, Guard> standardTimeouts;
    private final Map<Network, Guard> uploadTimeouts;

    public NetworkResilience(ResilienceConfig config) {
        this.config = config;
        Map<Network, Guard> circuits = new EnumMap<>(Network.class);
        Map<Network, Guard> standard = new EnumMap<>(Network.class);
        Map<Network, Guard> uploads = new EnumMap<>(Network.class);
        long standardMillis = Math.max(1L, config.timeout().toMillis());
        long uploadMillis = Math.max(1L, config.uploadTimeout().toMillis());
        long delayMillis = Math.max(1L, config.circuitBreakerDelay().toMillis());
        int volumeThreshold = Math.max(1, config.circuitBreakerRequestVolumeThreshold());
        int successThreshold = Math.max(1, config.circuitBreakerSuccessThreshold());
        double failureRatio = config.circuitBreakerFailureRatio();

        for (Network network : Network.values()) {
            String name = breakerName(network);
            circuits.put(network, Guard.create()
                    .withDescription("circuit-" + name)
                    .withCircuitBreaker()
                    .name(name)
                    .failOn(RuntimeException.class)
                    .skipOn(List.of(ImageTranscodingUnavailableException.class, KeyProviderUnavailableException.class))
                    .requestVolumeThreshold(volumeThreshold)
                    .failureRatio(failureRatio)
                    .delay(delayMillis, ChronoUnit.MILLIS)
                    .successThreshold(successThreshold)
                    .onStateChange(state -> logStateChange(network, state))
                    .done()
                    .build());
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
        this.circuitGuards = Map.copyOf(circuits);
        this.standardTimeouts = Map.copyOf(standard);
        this.uploadTimeouts = Map.copyOf(uploads);
    }

    private static void logStateChange(Network network, CircuitBreakerState state) {
        LogFields.event("circuit_breaker.changed")
                .and(LogField.NETWORK, network)
                .and(LogField.STATE, state)
                .log(LOG, state == CircuitBreakerState.CLOSED ? Level.INFO : Level.WARN, "circuit breaker changed");
    }

    public StepResult execute(Network network, String action, Supplier<StepResult> invocation) {
        Guard circuitGuard = circuitGuards.get(network);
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

    public CircuitBreakerState circuitState(Network network) {
        try {
            CircuitBreakerState state = CircuitBreakerMaintenance.get().currentState(breakerName(network));
            return state != null ? state : CircuitBreakerState.CLOSED;
        } catch (RuntimeException unavailable) {
            return CircuitBreakerState.CLOSED;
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
        CircuitBreakerMaintenance.get().reset(breakerName(network));
    }

    public void resetAllCircuitBreakers() {
        for (Network network : Network.values()) {
            CircuitBreakerMaintenance.get().reset(breakerName(network));
        }
    }

    public static String breakerName(Network network) {
        return "network-" + network.name().toLowerCase(Locale.ROOT);
    }

    static boolean isUploadAction(String action) {
        return action != null && action.toLowerCase(Locale.ROOT).contains("upload");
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
