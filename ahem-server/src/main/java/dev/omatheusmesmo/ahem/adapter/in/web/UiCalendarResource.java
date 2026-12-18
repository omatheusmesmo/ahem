package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.LocalDateTime;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService.Page;
import dev.omatheusmesmo.ahem.domain.Network;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@Path("/ui/calendar")
public class UiCalendarResource {

    private final Template calendar;
    private final CalendarUiService views;
    private final PublicationService publications;
    private final CalendarService calendarService;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiCalendarResource(
            @Location("ui/calendar.html") Template calendar,
            CalendarUiService views,
            PublicationService publications,
            CalendarService calendarService,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.calendar = calendar;
        this.views = views;
        this.publications = publications;
        this.calendarService = calendarService;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(
            @QueryParam("series") String series,
            @QueryParam("month") String month,
            @QueryParam("network") String network,
            @QueryParam("flash") String flash) {
        Page page = views.build(series, month, parseNetwork(network));
        TemplateInstance rendered = calendar
                .data("active", "calendar")
                .data("flash", blankToNull(flash))
                .data("page", page)
                .data("networks", Network.values());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("reschedule")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response reschedule(
            @FormParam("id") UUID id,
            @FormParam("series") String series,
            @FormParam("month") String month,
            @FormParam("localDateTime") String localDateTime,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        LocalDateTime slot = LocalDateTime.parse(localDateTime);
        publications.schedule(id, null, slot, null);
        String slug = series == null ? "" : series;
        calendarService.validate(slug, null, null);
        String monthParam = month == null ? "" : "&month=" + month;
        return UiWebFlash.redirect("/ui/calendar?series=" + slug + monthParam, "Publication rescheduled.");
    }

    private static Network parseNetwork(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return Network.valueOf(raw);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
