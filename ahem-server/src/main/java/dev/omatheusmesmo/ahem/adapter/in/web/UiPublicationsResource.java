package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.content.PublicationService.BulkApproval;
import dev.omatheusmesmo.ahem.application.limits.LimitExceededException;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService.BulkRow;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService.ListPage;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/publications")
public class UiPublicationsResource {

    private final Template publications;
    private final Template bulkConfirm;
    private final PublicationUiService views;
    private final PublicationService publicationsService;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final CurrentActor currentActor;

    @Inject
    UiPublicationsResource(
            @Location("ui/publications.html") Template publications,
            @Location("ui/bulk-confirm.html") Template bulkConfirm,
            PublicationUiService views,
            PublicationService publicationsService,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver,
            UiCsrf csrf,
            RoutingContext routingContext,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.publications = publications;
        this.bulkConfirm = bulkConfirm;
        this.views = views;
        this.publicationsService = publicationsService;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance list(
            @QueryParam("status") String status,
            @QueryParam("network") String network,
            @QueryParam("series") String series,
            @QueryParam("cursorCreatedAt") String cursorCreatedAt,
            @QueryParam("cursorId") String cursorId,
            @QueryParam("flash") String flash) {
        ListPage page = views.list(currentActor.userId(),
                parseStatus(status),
                parseNetwork(network),
                series,
                cursorCreatedAt,
                cursorId,
                currentActor.roleNames());
        TemplateInstance rendered = publications
                .data("active", "publications")
                .data("flash", blankToNull(flash))
                .data("page", page)
                .data("statuses", PublicationStatus.values())
                .data("networks", Network.values());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @GET
    @Path("bulk-confirm")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance bulkConfirmGet(
            @QueryParam("id") List<String> ids,
            @QueryParam("flash") String flash,
            @QueryParam("calendarBlocked") String calendarBlocked) {
        return renderBulkConfirm(ids, flash, "true".equals(calendarBlocked));
    }

    @POST
    @Path("bulk-confirm")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public TemplateInstance bulkConfirmPreview(@FormParam("id") List<String> ids, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            throw new WebApplicationException(
                    UiWebFlash.redirect("/ui/error?message=Invalid%20request", null));
        }
        return renderBulkConfirm(ids, null, false);
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("bulk-approve")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response bulkApprove(
            @FormParam("id") List<String> ids,
            @FormParam("force") String force,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        List<UUID> publicationIds = PublicationUiService.parseIds(ids.toArray(String[]::new));
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/publications/bulk-confirm?" + idQuery(publicationIds));
        }
        boolean forced = force != null && force.equals("true");
        try {
            BulkApproval approval = publicationsService.bulkApprove(currentActor.userId(), publicationIds, null, null, null,
                    forced);
            AuditActorResolver.ActorInfo actor = actorResolver.current();
            audit.record(actor.actor(), actor.actorType(), "PUBLICATION_BULK_APPROVED",
                    "count=" + publicationIds.size(), "SUCCESS", actor.clientAddress());
            approval.due().forEach(due -> audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE",
                    due.toString(), "SUCCESS", actor.clientAddress()));
            return UiWebFlash.redirect("/ui/publications", "Approved " + publicationIds.size() + " publication(s).");
        } catch (LimitExceededException refused) {
            return UiWebFlash.redirect("/ui/publications", refused.getMessage());
        } catch (CalendarViolationException violation) {
            String flash = URLEncoder.encode(violation.getMessage(), StandardCharsets.UTF_8);
            return Response.seeOther(URI.create("/ui/publications/bulk-confirm?"
                    + idQuery(publicationIds)
                    + "&calendarBlocked=true&flash="
                    + flash)).build();
        }
    }

    private TemplateInstance renderBulkConfirm(List<String> ids, String flash, boolean calendarBlocked) {
        List<UUID> publicationIds = PublicationUiService.parseIds(ids == null ? new String[0] : ids.toArray(String[]::new));
        List<BulkRow> rows = views.bulkRows(currentActor.userId(), publicationIds);
        TemplateInstance rendered = bulkConfirm
                .data("active", "publications")
                .data("flash", blankToNull(flash))
                .data("calendarBlocked", calendarBlocked)
                .data("calendarMessage", blankToNull(flash))
                .data("rows", rows)
                .data("ids", publicationIds)
                .data("stepUpFresh", stepUp.isWebStepUpFresh());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private static String idQuery(List<UUID> publicationIds) {
        return publicationIds.stream()
                .map(id -> "id=" + id)
                .collect(Collectors.joining("&"));
    }

    private static PublicationStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return PublicationStatus.valueOf(raw);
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
