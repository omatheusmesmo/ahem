package dev.omatheusmesmo.ahem.adapter.in.health;

import java.util.Locale;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;

import dev.omatheusmesmo.ahem.application.publishing.NetworkResilience;
import dev.omatheusmesmo.ahem.domain.Network;
import io.smallrye.faulttolerance.api.CircuitBreakerState;
import io.smallrye.health.api.HealthGroup;

/**
 * Exposes each network's circuit breaker state under {@code /q/health/group/networks} without
 * failing container readiness when a single provider is degraded.
 */
@HealthGroup("networks")
@ApplicationScoped
public class NetworkCircuitBreakerHealthCheck implements HealthCheck {

    static final String NAME = "Network circuit breakers";

    private final NetworkResilience resilience;

    public NetworkCircuitBreakerHealthCheck(NetworkResilience resilience) {
        this.resilience = resilience;
    }

    @Override
    public HealthCheckResponse call() {
        Map<Network, CircuitBreakerState> states = resilience.circuitStates();
        boolean healthy = true;
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME);
        for (Network network : Network.values()) {
            CircuitBreakerState state = states.getOrDefault(network, CircuitBreakerState.CLOSED);
            response.withData(network.name().toLowerCase(Locale.ROOT), state.name());
            if (state == CircuitBreakerState.OPEN) {
                healthy = false;
            }
        }
        return response.status(healthy).build();
    }
}
