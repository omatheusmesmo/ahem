package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;

import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.health.DispatcherHeartbeatHealthCheck;
import dev.omatheusmesmo.ahem.support.MutableClock;
import io.quarkus.scheduler.Scheduler;

class DispatcherLivenessTest {

    @Test
    void livenessFailsWhenHeartbeatExceedsThreePollIntervalsWhileSchedulerIsRunning() {
        Instant t0 = Instant.parse("2026-12-20T12:00:00Z");
        MutableClock clock = new MutableClock();
        clock.fix(t0);

        SchedulerConfig config = mock(SchedulerConfig.class);
        when(config.pollInterval()).thenReturn(Duration.ofSeconds(5));

        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.isRunning()).thenReturn(true);

        DispatcherHeartbeat heartbeat = new DispatcherHeartbeat(config, scheduler, clock);
        DispatcherHeartbeatHealthCheck check = new DispatcherHeartbeatHealthCheck(heartbeat);

        heartbeat.recordPoll();
        assertEquals(HealthCheckResponse.Status.UP, check.call().getStatus());
        assertTrue(heartbeat.snapshot().healthy());

        clock.advance(Duration.ofSeconds(15));
        assertEquals(HealthCheckResponse.Status.UP, check.call().getStatus());

        clock.advance(Duration.ofSeconds(1));
        assertEquals(HealthCheckResponse.Status.DOWN, check.call().getStatus());
        assertFalse(heartbeat.snapshot().healthy());

        when(scheduler.isRunning()).thenReturn(false);
        assertEquals(HealthCheckResponse.Status.UP, check.call().getStatus());
        assertTrue(heartbeat.snapshot().healthy());
    }
}
