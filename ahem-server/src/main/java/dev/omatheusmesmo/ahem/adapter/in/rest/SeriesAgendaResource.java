package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.AgendaDayResponse;
import dev.omatheusmesmo.ahem.api.AgendaPublicationResponse;
import dev.omatheusmesmo.ahem.api.AgendaResponse;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.task.AgendaMarkdownRenderer;
import dev.omatheusmesmo.ahem.application.task.AgendaService;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaDay;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaPublication;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaView;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/series/{slug}/agenda")
public class SeriesAgendaResource {

    private static final String TEXT_MARKDOWN = "text/markdown";

    private final AgendaService agendaService;

    private final CurrentActor currentActor;

    public SeriesAgendaResource(AgendaService agendaService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.agendaService = agendaService;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.READER)
    public AgendaResponse json(
            @PathParam("slug") String slug,
            @QueryParam("lang") String lang) {
        return toResponse(agendaService.build(currentActor.userId(), slug, lang));
    }

    @GET
    @Produces(TEXT_MARKDOWN + ";qs=0.5")
    @RolesAllowed(Roles.READER)
    public RestResponse<String> markdown(
            @PathParam("slug") String slug,
            @QueryParam("lang") String lang) {
        AgendaView view = agendaService.build(currentActor.userId(), slug, lang);
        String body = AgendaMarkdownRenderer.render(view);
        return RestResponse.ResponseBuilder.ok(body)
                .type(TEXT_MARKDOWN + "; charset=UTF-8")
                .build();
    }

    private static AgendaResponse toResponse(AgendaView view) {
        List<AgendaDayResponse> days = view.days().stream()
                .map(SeriesAgendaResource::toDayResponse)
                .toList();
        return new AgendaResponse(
                view.seriesSlug(),
                view.seriesTitle(),
                view.timezone().getId(),
                view.language().code(),
                days);
    }

    private static AgendaDayResponse toDayResponse(AgendaDay day) {
        List<AgendaPublicationResponse> publications = day.publications().stream()
                .map(SeriesAgendaResource::toPublicationResponse)
                .toList();
        return new AgendaDayResponse(day.date(), publications);
    }

    private static AgendaPublicationResponse toPublicationResponse(AgendaPublication entry) {
        Publication pub = entry.publication();
        return new AgendaPublicationResponse(
                pub.id(),
                pub.postId(),
                entry.postTitle(),
                entry.localTime(),
                pub.scheduledAt(),
                NetworkClientSettings.slug(pub.network()),
                pub.format().name(),
                pub.status().name(),
                pub.permalink(),
                entry.openTasks().stream().map(ManualTaskResource::toResponse).toList());
    }
}
