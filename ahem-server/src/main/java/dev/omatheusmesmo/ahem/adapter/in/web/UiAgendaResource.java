package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.web.AgendaUiService;
import dev.omatheusmesmo.ahem.application.web.AgendaUiService.MarkdownExport;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/agenda")
public class UiAgendaResource {

    private static final String MARKDOWN_MEDIA_TYPE = "text/markdown; charset=UTF-8";

    private final Template agendaTemplate;
    private final AgendaUiService views;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    private final CurrentActor currentActor;

    @Inject
    UiAgendaResource(
            @Location("ui/agenda.html") Template agendaTemplate,
            AgendaUiService views,
            UiCsrf csrf,
            RoutingContext routingContext, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.agendaTemplate = agendaTemplate;
        this.views = views;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(
            @QueryParam("series") String series,
            @QueryParam("lang") String lang,
            @QueryParam("flash") String flash) {
        AgendaUiService.Page page = views.build(currentActor.userId(), series, lang);
        TemplateInstance rendered = agendaTemplate
                .data("active", "agenda")
                .data("flash", blankToNull(flash))
                .data("page", page);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @GET
    @Path("markdown")
    @Produces(MARKDOWN_MEDIA_TYPE)
    public RestResponse<String> downloadMarkdown(
            @QueryParam("series") String series,
            @QueryParam("lang") String lang) {
        MarkdownExport export = views.exportMarkdown(currentActor.userId(), series, lang);
        String filename = "agenda-" + safeFilename(export.seriesSlug()) + ".md";
        return RestResponse.ResponseBuilder.ok(export.content(), MARKDOWN_MEDIA_TYPE)
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .build();
    }

    private static String safeFilename(String slug) {
        return slug.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
