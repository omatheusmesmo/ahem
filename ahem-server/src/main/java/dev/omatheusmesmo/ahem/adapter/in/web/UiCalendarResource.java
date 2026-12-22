package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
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

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.limits.LimitExceededException;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService.Page;
import dev.omatheusmesmo.ahem.application.web.ComposeUiService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/calendar")
public class UiCalendarResource {

    private static final String INVALID_MONTH_MESSAGE = "Month must be a year and month, for example 2027-07.";

    private static final int MAX_POSTS_PAGE = 10_000;

    private final Template calendar;
    private final CalendarUiService views;
    private final ComposeUiService composer;
    private final PublicationService publications;
    private final CalendarService calendarService;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    private final CurrentActor currentActor;

    @Inject
    UiCalendarResource(
            @Location("ui/calendar.html") Template calendar,
            CalendarUiService views,
            ComposeUiService composer,
            PublicationService publications,
            CalendarService calendarService,
            UiCsrf csrf,
            RoutingContext routingContext, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.calendar = calendar;
        this.views = views;
        this.composer = composer;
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
            @QueryParam("postsPage") int postsPage,
            @QueryParam("flash") String flash) {
        Page page = views.build(currentActor.userId(), series, month, parseNetwork(network));
        TemplateInstance rendered = calendar
                .data("active", "calendar")
                .data("flash", blankToNull(flash))
                .data("page", page)
                .data("networks", Network.values())
                .data("posts", composer.postsOf(currentActor.userId(), page.seriesSlug(),
                        Math.clamp(postsPage, 0, MAX_POSTS_PAGE)))
                .data("canCompose", currentActor.roleNames().contains(Roles.EDITOR));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.EDITOR)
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
        String slug = series == null ? "" : series;
        YearMonth yearMonth;
        try {
            yearMonth = parseMonth(month);
        } catch (DateTimeParseException invalid) {
            return UiWebFlash.redirect(calendarUrl(slug, null), INVALID_MONTH_MESSAGE);
        }
        LocalDateTime slot = LocalDateTime.parse(localDateTime);
        try {
            publications.schedule(currentActor.userId(), id, null, slot, null);
        } catch (LimitExceededException refused) {
            return UiWebFlash.redirect(calendarUrl(slug, yearMonth), refused.getMessage());
        }
        calendarService.validate(currentActor.userId(), slug, null, null);
        return UiWebFlash.redirect(calendarUrl(slug, yearMonth), "Publication rescheduled.");
    }

    private static YearMonth parseMonth(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return YearMonth.parse(raw);
    }

    private static String calendarUrl(String slug, YearMonth month) {
        String url = "/ui/calendar?series=" + URLEncoder.encode(slug, StandardCharsets.UTF_8);
        if (month == null) {
            return url;
        }
        return url + "&month=" + URLEncoder.encode(month.toString(), StandardCharsets.UTF_8);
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
