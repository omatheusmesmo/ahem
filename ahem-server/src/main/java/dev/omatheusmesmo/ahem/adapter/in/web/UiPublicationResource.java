package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.limits.LimitExceededException;
import dev.omatheusmesmo.ahem.application.security.LockdownActiveException;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService.DetailPage;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.security.ForbiddenException;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/publication")
public class UiPublicationResource {

    private final Template publication;
    private final Template publicationEdit;
    private final Template actionConfirm;
    private final PublicationUiService views;
    private final PublicationService publications;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final CurrentActor currentActor;

    @Inject
    UiPublicationResource(
            @Location("ui/publication.html") Template publication,
            @Location("ui/publication-edit.html") Template publicationEdit,
            @Location("ui/action-confirm.html") Template actionConfirm,
            PublicationUiService views,
            PublicationService publications,
            AuditService audit,
            AuditActorResolver actorResolver,
            StepUpGuard stepUp,
            UiCsrf csrf,
            RoutingContext routingContext,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.publication = publication;
        this.publicationEdit = publicationEdit;
        this.views = views;
        this.publications = publications;
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.actionConfirm = actionConfirm;
        this.stepUp = stepUp;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance detail(@QueryParam("id") UUID id, @QueryParam("flash") String flash) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        TemplateInstance rendered = publication
                .data("active", "publications")
                .data("flash", blankToNull(flash))
                .data("page", page)
                .data("canCompose", currentActor.roleNames().contains(Roles.EDITOR));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.EDITOR)
    @GET
    @Path("edit")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance edit(@QueryParam("id") UUID id, @QueryParam("flash") String flash) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        if (!page.canEdit()) {
            throw new WebApplicationException(
                    UiWebFlash.redirect("/ui/publication?id=" + id, "This publication cannot be edited."));
        }
        TemplateInstance rendered = publicationEdit
                .data("active", "publications")
                .data("flash", blankToNull(flash))
                .data("page", page);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    /**
     * The per item fields have names that depend on the publication, so they are read from the whole form.
     * Quarkus REST does not copy a form to the Vert.x request, which therefore has no form attributes here.
     */
    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("edit")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response saveEdit(
            @FormParam("id") UUID id,
            @FormParam("version") long version,
            @FormParam("aiGenerated") String aiGenerated,
            @FormParam("madeForKids") String madeForKids,
            @FormParam("csrf-token") String token,
            MultivaluedMap<String, String> form) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        DetailPage current = views.detail(currentActor.userId(), id, currentActor.roleNames());
        if (!current.canEdit()) {
            return UiWebFlash.redirect("/ui/publication?id=" + id, "This publication cannot be edited.");
        }
        List<PublicationItem> items = mergeItems(current, form);
        Boolean ai = current.editableAi() ? aiFlagged(aiGenerated) : null;
        Boolean kids = current.youTube() ? parseMadeForKids(madeForKids) : null;
        publications.update(currentActor.userId(), id, version, null, ai, kids, items);
        return UiWebFlash.redirect("/ui/publication?id=" + id, "Publication updated.");
    }

    @GET
    @Path("confirm")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance confirm(
            @QueryParam("id") UUID id,
            @QueryParam("action") String action,
            @QueryParam("flash") String flash) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        boolean calendarBlocked = flash != null && !flash.isBlank();
        TemplateInstance rendered = actionConfirm
                .data("active", "publications")
                .data("flash", blankToNull(flash))
                .data("page", page)
                .data("action", action)
                .data("allowed", currentActor.roles().contains(requiresApprover(action) ? Role.APPROVER : Role.EDITOR))
                .data("calendarBlocked", calendarBlocked)
                .data("calendarMessage", blankToNull(flash))
                .data("stepUpFresh", stepUp.isWebStepUpFresh());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response action(
            @FormParam("id") UUID id,
            @FormParam("action") String action,
            @FormParam("force") String force,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        if (requiresApprover(action) && !currentActor.roles().contains(Role.APPROVER)) {
            throw new ForbiddenException();
        }
        if (requiresStepUp(action) && !stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(
                    "/ui/publication/confirm?id=" + id + "&action=" + encodeFlash(String.valueOf(action)));
        }
        boolean forced = force != null && force.equals("true");
        try {
            AuditActorResolver.ActorInfo actor = actorResolver.current();
            String target = id == null ? null : id.toString();
            switch (action) {
                case "approve" -> {
                    boolean due = publications
                            .approvedImmediately(publications.approve(currentActor.userId(), id, forced).publication());
                    audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED", target, "SUCCESS",
                            actor.clientAddress());
                    if (due) {
                        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE", target, "SUCCESS",
                                actor.clientAddress());
                    }
                }
                case "unapprove", "cancel" -> {
                    return stop(id, action);
                }
                case "retry" -> {
                    publications.retry(currentActor.userId(), id);
                    audit.record(actor.actor(), actor.actorType(), "PUBLICATION_RETRIED", target, "SUCCESS",
                            actor.clientAddress());
                }
                case "publish_now" -> {
                    publications.publishNow(currentActor.userId(), id);
                    audit.record(actor.actor(), actor.actorType(), "PUBLICATION_PUBLISH_NOW", target, "SUCCESS",
                            actor.clientAddress());
                }
                default -> {
                    return UiWebFlash.redirect("/ui/publication?id=" + id, "Unknown action.");
                }
            }
            return UiWebFlash.redirect("/ui/publication?id=" + id, "Action completed: " + action);
        } catch (LockdownActiveException | LimitExceededException refused) {
            return UiWebFlash.redirect("/ui/publication?id=" + id, refused.getMessage());
        } catch (CalendarViolationException violation) {
            if ("approve".equals(action) && !forced) {
                String message = encodeFlash(violation.getMessage());
                return Response.seeOther(URI.create("/ui/publication/confirm?id="
                        + id
                        + "&action=approve&flash="
                        + message)).build();
            }
            return UiWebFlash.redirect("/ui/publication?id=" + id, violation.getMessage());
        }
    }

    private Response stop(UUID id, String action) {
        try {
            if ("cancel".equals(action)) {
                publications.cancel(currentActor.userId(), id);
            } else {
                publications.unapprove(currentActor.userId(), id);
            }
        } catch (ConcurrentUpdateException | DomainException refused) {
            return UiWebFlash.redirect("/ui/publication?id=" + id, refused.getMessage());
        }
        return UiWebFlash.redirect("/ui/publication?id=" + id, "Action completed: " + action);
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("schedule")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response schedule(
            @FormParam("id") UUID id,
            @FormParam("localDateTime") String localDateTime,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        LocalDateTime slot = LocalDateTime.parse(localDateTime);
        try {
            publications.schedule(currentActor.userId(), id, null, slot, null);
        } catch (LimitExceededException refused) {
            return UiWebFlash.redirect("/ui/publication?id=" + id, refused.getMessage());
        }
        return UiWebFlash.redirect("/ui/publication?id=" + id, "Schedule updated.");
    }

    private List<PublicationItem> mergeItems(DetailPage current, MultivaluedMap<String, String> form) {
        var loaded = publications.getDetail(currentActor.userId(), current.id());
        List<PublicationItem> items = new ArrayList<>();
        for (PublicationItem item : loaded.publication().items()) {
            String text = submittedValue(form, "text-" + item.position());
            String title = submittedValue(form, "title-" + item.position());
            if (text == null) {
                text = item.text();
            }
            if (title == null) {
                title = item.title();
            } else if (title.isBlank()) {
                title = null;
            }
            String altText = submittedValue(form, "altText-" + item.position());
            if (altText == null) {
                altText = item.altText();
            }
            List<PublicationItemMedia> media = item.media();
            if (current.mediaAltTextSupported()) {
                media = media.stream().map(attachment -> withSubmittedAltText(form, item, attachment)).toList();
                if (!item.media().isEmpty()) {
                    altText = null;
                }
            }
            items.add(new PublicationItem(item.id(), item.position(), title, text, media, altText));
        }
        return items;
    }

    private static String submittedValue(MultivaluedMap<String, String> form, String name) {
        String value = form.getFirst(name);
        return value == null ? null : value.replace("\r\n", "\n");
    }

    private static PublicationItemMedia withSubmittedAltText(MultivaluedMap<String, String> form, PublicationItem item,
            PublicationItemMedia attachment) {
        String submitted = submittedValue(form, "altText-" + item.position() + "-" + attachment.position());
        if (submitted == null) {
            submitted = attachment.altText() != null || item.media().size() != 1 ? attachment.altText()
                    : item.altText();
        }
        return new PublicationItemMedia(attachment.mediaAssetId(), attachment.position(), attachment.role(),
                submitted);
    }

    private static boolean requiresApprover(String action) {
        return "approve".equals(action) || "publish_now".equals(action) || "retry".equals(action);
    }

    private static boolean aiFlagged(String value) {
        return "true".equals(value) || "on".equalsIgnoreCase(value);
    }

    private static Boolean parseMadeForKids(String value) {
        if ("true".equals(value)) {
            return Boolean.TRUE;
        }
        if ("false".equals(value)) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static boolean requiresStepUp(String action) {
        return "approve".equals(action) || "publish_now".equals(action) || "retry".equals(action);
    }

    private static String encodeFlash(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
