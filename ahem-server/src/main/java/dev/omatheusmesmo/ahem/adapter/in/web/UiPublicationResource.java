package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.content.PublicationService.PublicationDetail;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService.DetailPage;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.RejectedFieldException;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.security.ForbiddenException;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/publication")
public class UiPublicationResource {

    private static final String STALE = "Someone else changed this publication after you opened it, so nothing was"
            + " saved. Copy what you want to keep, then reload the page.";

    private static final Set<String> CONFIRMABLE = Set.of("approve", "unapprove", "cancel", "retry",
            "publish_now");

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
    public TemplateInstance detail(@QueryParam("id") UUID id, @QueryParam("flash") String flash,
            @QueryParam("localDateTime") String localDateTime) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        UiForm form = localDateTime == null ? UiForm.NONE
                : UiForm.of(id, UiForm.pairs("localDateTime", localDateTime), null, null);
        return detailPage(page, UiNotice.text(flash), form);
    }

    private TemplateInstance detailPage(DetailPage page, String flash, UiForm form) {
        return detailPage(page, flash, form, false);
    }

    private TemplateInstance detailPage(DetailPage page, String flash, UiForm form, boolean calendarBlocked) {
        TemplateInstance rendered = publication
                .data("active", "publications")
                .data("flash", flash)
                .data("form", form)
                .data("page", page)
                .data("approvesOnSchedule", currentActor.roles().contains(Role.APPROVER))
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("calendarBlocked", calendarBlocked)
                .data("canCompose", currentActor.roleNames().contains(Roles.EDITOR));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.EDITOR)
    @GET
    @Path("edit")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance edit(@QueryParam("id") UUID id) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        requireEditable(page);
        return editPage(page, page.version(), UiForm.NONE);
    }

    private TemplateInstance editPage(DetailPage page, Long version, UiForm form) {
        TemplateInstance rendered = publicationEdit
                .data("active", "publications")
                .data("flash", null)
                .data("form", form)
                .data("version", version)
                .data("page", page);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private static void requireEditable(DetailPage page) {
        if (!page.canEdit()) {
            throw ProblemType.ILLEGAL_STATUS_TRANSITION.problem()
                    .withDetail("This publication cannot be edited.")
                    .with("reload", "/ui/publication?id=" + page.id())
                    .build();
        }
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
        csrf.require(routingContext, token);
        DetailPage current = views.detail(currentActor.userId(), id, currentActor.roleNames());
        requireEditable(current);
        List<PublicationItem> items = mergeItems(current, form);
        Boolean ai = current.editableAi() ? aiFlagged(aiGenerated) : null;
        Boolean kids = current.youTube() ? parseMadeForKids(madeForKids) : null;
        try {
            publications.update(currentActor.userId(), id, version, null, ai, kids, items);
        } catch (PreconditionFailedException | ConcurrentUpdateException stale) {
            return refusedEdit(409, current, version, form, null, STALE);
        } catch (RejectedFieldException rejected) {
            return refusedEdit(422, current, version, form, rejected.field(), rejected.getMessage());
        } catch (DomainException refused) {
            return refusedEdit(422, current, version, form, null, refused.getMessage());
        }
        return UiWebFlash.redirect("/ui/publication?id=" + id, UiNotice.PUBLICATION_UPDATED);
    }

    /**
     * The hidden version stays the one that was submitted, so that sending a stale form again cannot overwrite
     * the change of somebody else.
     */
    private Response refusedEdit(int status, DetailPage current, long version,
            MultivaluedMap<String, String> submitted, String field, String message) {
        UiForm form = UiForm.of(current.id(), UiForm.typed(submitted), field, message);
        return Response.status(status).type(MediaType.TEXT_HTML).entity(editPage(current, version, form)).build();
    }

    @GET
    @Path("confirm")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance confirm(@QueryParam("id") UUID id, @QueryParam("action") String action,
            @QueryParam("version") Long version) {
        if (action == null || !CONFIRMABLE.contains(action)) {
            throw ProblemType.INVALID_REQUEST.problem().build();
        }
        return confirmPage(id, action, version, null);
    }

    private TemplateInstance confirmPage(UUID id, String action, Long version, String calendarMessage) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        if (approves(action) && !Objects.equals(version, page.version())) {
            throw changedMeanwhile(id);
        }
        TemplateInstance rendered = actionConfirm
                .data("active", "publications")
                .data("flash", null)
                .data("page", page)
                .data("action", action)
                .data("version", version)
                .data("allowed", currentActor.roles().contains(requiresApprover(action) ? Role.APPROVER : Role.EDITOR))
                .data("calendarBlocked", calendarMessage != null)
                .data("calendarMessage", calendarMessage)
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
            @FormParam("version") Long version,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        if (requiresApprover(action) && !currentActor.roles().contains(Role.APPROVER)) {
            throw new ForbiddenException();
        }
        if (requiresStepUp(action) && !stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(
                    "/ui/publication/confirm?id=" + id + "&action=" + encode(String.valueOf(action))
                            + (version == null ? "" : "&version=" + version));
        }
        boolean forced = force != null && force.equals("true");
        try {
            AuditActorResolver.ActorInfo actor = actorResolver.current();
            String target = id == null ? null : id.toString();
            UiNotice done;
            switch (action == null ? "" : action) {
                case "approve" -> {
                    recordApproval(publications.approve(currentActor.userId(), id, forced, version));
                    done = UiNotice.APPROVED;
                }
                case "unapprove", "cancel" -> {
                    return stop(id, action);
                }
                case "retry" -> {
                    publications.retry(currentActor.userId(), id);
                    audit.record(actor.actor(), actor.actorType(), "PUBLICATION_RETRIED", target, "SUCCESS",
                            actor.clientAddress());
                    done = UiNotice.RETRIED;
                }
                case "publish_now" -> {
                    publications.publishNow(currentActor.userId(), id, version);
                    audit.record(actor.actor(), actor.actorType(), "PUBLICATION_PUBLISH_NOW", target, "SUCCESS",
                            actor.clientAddress());
                    done = UiNotice.PUBLISH_REQUESTED;
                }
                default -> throw ProblemType.INVALID_REQUEST.problem().build();
            }
            return UiWebFlash.redirect("/ui/publication?id=" + id, done);
        } catch (ConcurrentUpdateException stale) {
            throw changedMeanwhile(id);
        } catch (CalendarViolationException violation) {
            if ("approve".equals(action) && !forced) {
                return Response.status(Response.Status.CONFLICT)
                        .type(MediaType.TEXT_HTML)
                        .entity(confirmPage(id, action, version, violation.getMessage()))
                        .build();
            }
            throw violation;
        }
    }

    private Response stop(UUID id, String action) {
        boolean cancel = "cancel".equals(action);
        try {
            if (cancel) {
                publications.cancel(currentActor.userId(), id);
            } else {
                publications.unapprove(currentActor.userId(), id);
            }
        } catch (DomainException refused) {
            return refusedStop(id, refused.getMessage());
        }
        return UiWebFlash.redirect("/ui/publication?id=" + id, cancel ? UiNotice.CANCELLED : UiNotice.UNAPPROVED);
    }

    private Response refusedStop(UUID id, String message) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        UiForm form = UiForm.of(id, Map.of(), null, message);
        return Response.status(422).type(MediaType.TEXT_HTML).entity(detailPage(page, null, form)).build();
    }

    /**
     * For an approver, scheduling on this page is the approval: the page shows the content next to the form. It
     * therefore asks for what an approval asks for: a fresh second factor and the version that was shown.
     */
    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("schedule")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response schedule(
            @FormParam("id") UUID id,
            @FormParam("localDateTime") String localDateTime,
            @FormParam("version") Long version,
            @FormParam("force") String force,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        boolean approves = currentActor.roles().contains(Role.APPROVER);
        if (approves && !stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/publication?id=" + id + "&localDateTime="
                    + encode(Objects.toString(localDateTime, "")));
        }
        try {
            LocalDateTime local = LocalDateTime.parse(Objects.toString(localDateTime, ""));
            if (!approves) {
                publications.schedule(currentActor.userId(), id, null, local, null);
                return UiWebFlash.redirect("/ui/publication?id=" + id, UiNotice.SCHEDULE_UPDATED);
            }
            if (version == null) {
                return refusedSchedule(409, id, localDateTime, STALE, false);
            }
            recordApproval(publications.scheduleAndApprove(currentActor.userId(), id, null, local, null,
                    "true".equals(force), version));
            return UiWebFlash.redirect("/ui/publication?id=" + id, UiNotice.SCHEDULED_AND_APPROVED);
        } catch (DateTimeException unreadable) {
            return refusedSchedule(422, id, localDateTime, "Enter a date and a time.", false);
        } catch (DomainException refused) {
            return refusedSchedule(422, id, localDateTime, refused.getMessage(), false);
        } catch (CalendarViolationException violation) {
            return refusedSchedule(409, id, localDateTime, violation.getMessage(), true);
        } catch (PreconditionFailedException stale) {
            return refusedSchedule(409, id, localDateTime, STALE, false);
        } catch (ConcurrentUpdateException stale) {
            throw changedMeanwhile(id);
        }
    }

    private Response refusedSchedule(int status, UUID id, String typed, String message, boolean calendarBlocked) {
        DetailPage page = views.detail(currentActor.userId(), id, currentActor.roleNames());
        UiForm form = UiForm.of(id, UiForm.pairs("localDateTime", typed), "localDateTime", message);
        return Response.status(status)
                .type(MediaType.TEXT_HTML)
                .entity(detailPage(page, null, form, calendarBlocked))
                .build();
    }

    private void recordApproval(PublicationDetail detail) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        String target = detail.publication().id().toString();
        audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED", target, "SUCCESS",
                actor.clientAddress());
        if (publications.approvedImmediately(detail.publication())) {
            audit.record(actor.actor(), actor.actorType(), "PUBLICATION_APPROVED_DUE", target, "SUCCESS",
                    actor.clientAddress());
        }
    }

    private static HttpProblem changedMeanwhile(UUID id) {
        return ProblemType.CONCURRENT_UPDATE.problem().with("reload", "/ui/publication?id=" + id).build();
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

    private static boolean approves(String action) {
        return "approve".equals(action) || "publish_now".equals(action);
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

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

}
