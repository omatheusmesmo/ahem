package dev.omatheusmesmo.ahem.adapter.in.health;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import dev.omatheusmesmo.ahem.domain.Series;

/**
 * Scheduling converts wall clock slots to instants, which needs the time zone rules to be present in
 * the executable. This check converts a known slot and reports the server as not ready when the
 * result is wrong, instead of letting it publish at the wrong hour.
 */
@Readiness
@ApplicationScoped
public class TimeZoneDataHealthCheck implements HealthCheck {

    static final String NAME = "Time zone data";
    private static final LocalDateTime KNOWN_SLOT = LocalDateTime.of(2026, 7, 1, 9, 0);
    private static final Instant KNOWN_INSTANT = Instant.parse("2026-07-01T12:00:00Z");

    @Override
    public HealthCheckResponse call() {
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME).withData("zone",
                Series.DEFAULT_TIMEZONE);
        try {
            Series series = new Series(new UUID(0, 0), new UUID(0, 0), "health", "health", ZoneId.of(Series.DEFAULT_TIMEZONE));
            Instant converted = series.instantAt(KNOWN_SLOT);
            return response.withData("slot", KNOWN_SLOT.toString()).withData("instant", converted.toString())
                    .status(KNOWN_INSTANT.equals(converted)).build();
        } catch (DateTimeException missingRules) {
            return response.withData("error", missingRules.getMessage()).down().build();
        }
    }
}
