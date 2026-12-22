package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.application.OffsetClock;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.arc.properties.IfBuildProperty;

/**
 * Test-only clock control endpoint for end-to-end runs. Compiled out of production builds unless
 * {@code ahem.test.clock-control.enabled=true} is set at build time.
 */
@Path("/api/v1/test/clock")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.INSTANCE_ADMIN)
@IfBuildProperty(name = "ahem.test.clock-control.enabled", stringValue = "true")
public class TestClockResource {

    private final OffsetClock clock;

    public TestClockResource(OffsetClock clock) {
        this.clock = clock;
    }

    @GET
    public ClockStatusResponse status() {
        return currentStatus();
    }

    @POST
    @Path("/advance")
    @Consumes(MediaType.APPLICATION_JSON)
    public ClockStatusResponse advance(@Valid @NotNull ClockAdvanceRequest request) {
        Duration delta = parseDelta(request);
        clock.advance(delta);
        return currentStatus();
    }

    @POST
    @Path("/reset")
    public ClockStatusResponse reset() {
        clock.reset();
        return currentStatus();
    }

    private ClockStatusResponse currentStatus() {
        return new ClockStatusResponse(clock.instant(), clock.offset().toString());
    }

    private static Duration parseDelta(ClockAdvanceRequest request) {
        if (request.duration() != null && !request.duration().isBlank()) {
            try {
                return Duration.parse(request.duration().trim());
            } catch (DateTimeParseException e) {
                throw new DomainException("Invalid ISO-8601 duration: " + request.duration());
            }
        }
        if (request.seconds() != null) {
            return Duration.ofSeconds(request.seconds());
        }
        throw new DomainException("Provide either duration or seconds");
    }

    @JqMapped
    public record ClockAdvanceRequest(
            @JqName("duration") String duration,
            @JqName("seconds") Long seconds) {
    }

    @JqMapped
    public record ClockStatusResponse(
            @JqName("now") Instant now,
            @JqName("offset") String offset) {
    }
}
