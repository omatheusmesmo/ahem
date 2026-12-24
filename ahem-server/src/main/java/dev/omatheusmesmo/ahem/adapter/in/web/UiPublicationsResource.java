package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;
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
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.content.PublicationService.BulkApproval;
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
            @QueryParam("flash") String flash,
            @QueryParam("n") int count) {
        if (cursorCreatedAt != null && !cursorCreatedAt.isBlank()) {
            UiInput.parse(() -> Instant.parse(cursorCreatedAt));
        }
        if (cursorId != null && !cursorId.isBlank()) {
            UiInput.parse(() -> UUID.fromString(cursorId));
        }
        ListPage page = views.list(currentActor.userId(),
                parseStatus(status),
                parseNetwork(network),
                series,
                cursorCreatedAt,
                cursorId,
                currentActor.roleNames());
        TemplateInstance rendered = publications
                .data("active", "publications")
                .data("flash", UiNotice.text(flash, count, 0))
                .data("page", page)
                .data("statuses", PublicationStatus.values())
                .data("networks", Network.values());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @GET
    @Path("bulk-confirm")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance bulkConfirmGet(@QueryParam("id") List<String> ids) {
        return renderBulkConfirm(ids, null);
    }

    @POST
    @Path("bulk-confirm")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance bulkConfirmPreview(@FormParam("id") List<String> ids, @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        return renderBulkConfirm(ids, null);
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("bulk-approve")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response bulkApprove(
            @FormParam("id") List<String> ids,
            @FormParam("force") String force,
            @FormParam("reviewed") List<String> reviewed,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        List<UUID> publicationIds = UiInput.parse(() -> PublicationUiService.parseIds(ids.toArray(String[]::new)));
        Map<UUID, Long> reviewedVersions = UiInput.parse(() -> PublicationUiService.parseReviewed(reviewed));
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/publications/bulk-confirm?" + idQuery(publicationIds));
        }
        boolean forced = force != null && force.equals("true");
        try {
            BulkApproval approval = publicationsService.bulkApprove(currentActor.userId(), publicationIds, null, null, null,
                    forced, reviewedVersions);
            AuditActorResolver.ActorInfo actor = actorResolver.current();
            audit.record(actor.actor(), actor.actorType(), "PUBLICATION_BULK_APPROVED",
                    "count=" + publicationIds.size(), "SUCCESS", actor.clientAddress());
            approval.due().forEach(due -> audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE",
                    due.toString(), "SUCCESS", actor.clientAddress()));
            return UiWebFlash.redirect("/ui/publications", UiNotice.BULK_APPROVED, publicationIds.size());
        } catch (ConcurrentUpdateException stale) {
            throw ProblemType.CONCURRENT_UPDATE.problem()
                    .with("reload", "/ui/publications/bulk-confirm?" + idQuery(publicationIds))
                    .build();
        } catch (CalendarViolationException violation) {
            return Response.status(Response.Status.CONFLICT)
                    .type(MediaType.TEXT_HTML)
                    .entity(renderBulkConfirm(ids, violation.getMessage()))
                    .build();
        }
    }

    private TemplateInstance renderBulkConfirm(List<String> ids, String calendarMessage) {
        List<UUID> publicationIds = UiInput.parse(
                () -> PublicationUiService.parseIds(ids == null ? new String[0] : ids.toArray(String[]::new)));
        List<BulkRow> rows = views.bulkRows(currentActor.userId(), publicationIds);
        TemplateInstance rendered = bulkConfirm
                .data("active", "publications")
                .data("flash", null)
                .data("calendarBlocked", calendarMessage != null)
                .data("calendarMessage", calendarMessage)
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
        return UiInput.parse(() -> PublicationStatus.valueOf(raw));
    }

    private static Network parseNetwork(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return UiInput.parse(() -> Network.valueOf(raw));
    }

}
