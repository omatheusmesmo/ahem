package dev.omatheusmesmo.ahem.adapter.in.health;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Liveness;

import dev.omatheusmesmo.ahem.application.publishing.DispatcherHeartbeat;
import dev.omatheusmesmo.ahem.application.publishing.DispatcherHeartbeat.Snapshot;

/**
 * Fails liveness when the scheduler is running and the dispatcher has not completed a poll within
 * three poll intervals.
 */
@Liveness
@ApplicationScoped
public class DispatcherHeartbeatHealthCheck implements HealthCheck {

    static final String NAME = "Dispatcher heartbeat";

    private final DispatcherHeartbeat heartbeat;

    public DispatcherHeartbeatHealthCheck(DispatcherHeartbeat heartbeat) {
        this.heartbeat = heartbeat;
    }

    @Override
    public HealthCheckResponse call() {
        Snapshot snapshot = heartbeat.snapshot();
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("schedulerRunning", snapshot.schedulerRunning())
                .withData("ageSeconds", snapshot.age().toSeconds())
                .withData("maxAgeSeconds", snapshot.maxAllowedAge().toSeconds())
                .status(snapshot.healthy());
        if (snapshot.lastPollAt() != null) {
            response.withData("lastPollAt", snapshot.lastPollAt().toString());
        }
        return response.build();
    }
}
