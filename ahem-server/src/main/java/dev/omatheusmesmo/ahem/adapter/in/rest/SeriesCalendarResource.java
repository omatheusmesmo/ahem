package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.api.CalendarDayResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/series/{slug}/calendar")
@Produces(MediaType.APPLICATION_JSON)
public class SeriesCalendarResource {

    private final CalendarService calendarService;

    private final CurrentActor currentActor;

    public SeriesCalendarResource(CalendarService calendarService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.calendarService = calendarService;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public CalendarResponse calendar(
            @PathParam("slug") String slug,
            @QueryParam("from") LocalDate from,
            @QueryParam("to") LocalDate to) {
        CalendarService.CalendarView view = calendarService.calendar(currentActor.userId(), slug, from, to);
        List<CalendarDayResponse> days = new ArrayList<>();
        for (Map.Entry<LocalDate, List<UUID>> entry : view.days().entrySet()) {
            days.add(new CalendarDayResponse(entry.getKey(), entry.getValue()));
        }
        return new CalendarResponse(days, toResponses(view.findings()));
    }

    @POST
    @Path("/validate")
    @RolesAllowed(Roles.READER)
    public List<CalendarFindingResponse> validate(
            @PathParam("slug") String slug,
            @QueryParam("from") LocalDate from,
            @QueryParam("to") LocalDate to) {
        return toResponses(calendarService.validate(currentActor.userId(), slug, from, to));
    }

    @POST
    @Path("/apply-default-slots")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<ApplyDefaultSlotsResponse> applyDefaultSlots(
            @PathParam("slug") String slug,
            @Valid ApplyDefaultSlotsRequest request) {
        int scheduled = calendarService.applyDefaultSlots(currentActor.userId(), slug, request.startDate());
        return RestResponse.ok(new ApplyDefaultSlotsResponse(scheduled));
    }

    private static List<CalendarFindingResponse> toResponses(List<CalendarFinding> findings) {
        return findings.stream()
                .map(f -> new CalendarFindingResponse(
                        f.rule().name(),
                        f.severity().name(),
                        f.date(),
                        f.publicationIds(),
                        f.message()))
                .toList();
    }
}
