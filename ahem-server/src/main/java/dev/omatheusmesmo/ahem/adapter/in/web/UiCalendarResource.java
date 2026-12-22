package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Objects;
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

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService.Page;
import dev.omatheusmesmo.ahem.application.web.ComposeUiService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/calendar")
public class UiCalendarResource {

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
        UiInput.parse(() -> parseMonth(month));
        return calendarPage(series, month, parseNetwork(network), postsPage, UiNotice.text(flash), UiForm.NONE);
    }

    private TemplateInstance calendarPage(String series, String month, Network network, int postsPage, String flash,
            UiForm form) {
        Page page = views.build(currentActor.userId(), series, month, network);
        TemplateInstance rendered = calendar
                .data("active", "calendar")
                .data("flash", flash)
                .data("form", form)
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
        csrf.require(routingContext, token);
        String slug = series == null ? "" : series;
        YearMonth yearMonth = UiInput.parse(() -> parseMonth(month));
        try {
            publications.schedule(currentActor.userId(), id, null, LocalDateTime.parse(Objects.toString(localDateTime, "")),
                    null);
        } catch (DateTimeException unreadable) {
            return refusedSlot(slug, yearMonth, id, localDateTime, "Enter a date and a time.");
        } catch (DomainException refused) {
            return refusedSlot(slug, yearMonth, id, localDateTime, refused.getMessage());
        } catch (ConcurrentUpdateException stale) {
            throw ProblemType.CONCURRENT_UPDATE.problem().with("reload", calendarUrl(slug, yearMonth)).build();
        }
        calendarService.validate(currentActor.userId(), slug, null, null);
        return UiWebFlash.redirect(calendarUrl(slug, yearMonth), UiNotice.RESCHEDULED);
    }

    private Response refusedSlot(String slug, YearMonth month, UUID id, String typed, String message) {
        UiForm form = UiForm.of(id, UiForm.pairs("localDateTime", typed), "localDateTime", message);
        return Response.status(422)
                .type(MediaType.TEXT_HTML)
                .entity(calendarPage(slug, month == null ? null : month.toString(), null, 0, null, form))
                .build();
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
        return UiInput.parse(() -> Network.valueOf(raw));
    }
}
