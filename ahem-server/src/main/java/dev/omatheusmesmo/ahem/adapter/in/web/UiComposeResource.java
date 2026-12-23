package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionRefusedException;
import dev.omatheusmesmo.ahem.application.web.ComposeDraft;
import dev.omatheusmesmo.ahem.application.web.ComposePage;
import dev.omatheusmesmo.ahem.application.web.ComposeUiService;
import dev.omatheusmesmo.ahem.application.web.InvalidDraftException;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

/**
 * The composer. It works without scripts: one form, whose buttons rearrange it, preview it, save it or
 * create the drafts, and the page is rendered again with what was typed. A save or a draft creation that is
 * refused answers 422, or 409 when the composition changed meanwhile.
 */
@RolesAllowed(Roles.EDITOR)
@Path("/ui/compose/{id}")
public class UiComposeResource {

    private static final String STALE = "The composition changed since you opened this page, so nothing was saved."
            + " Copy what you want to keep, then open the current version.";

    private static final int REFUSED = 422;

    private static final int CHANGED = RestResponse.StatusCode.CONFLICT;

    private static final String NOT_APPLIED = "The composition was saved, but no draft was created: ";

    private final Template compose;
    private final ComposeUiService views;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final CurrentActor currentActor;

    UiComposeResource(@Location("ui/compose.html") Template compose, ComposeUiService views, UiCsrf csrf,
            RoutingContext routingContext, CurrentActor currentActor) {
        this.compose = compose;
        this.views = views;
        this.csrf = csrf;
        this.routingContext = routingContext;
        this.currentActor = currentActor;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@PathParam("id") UUID postId) {
        UUID owner = currentActor.userId();
        return render(views.page(owner, postId, views.draft(owner, postId), List.of(), ""), null, null);
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public RestResponse<TemplateInstance> submit(@PathParam("id") UUID postId,
            @FormParam(UiCsrf.FORM_FIELD) String token, MultivaluedMap<String, String> form) {
        csrf.require(routingContext, token);
        UUID owner = currentActor.userId();
        String action = form.getFirst("action") == null ? "preview" : form.getFirst("action");
        ComposeDraft draft = ComposeForm.edit(ComposeForm.read(form), action);
        return switch (action) {
            case "save" -> save(owner, postId, draft);
            case "drafts" -> createDrafts(owner, postId, draft, false);
            case "drafts-valid" -> createDrafts(owner, postId, draft, true);
            default -> RestResponse.ok(render(views.page(owner, postId, draft, List.of(), action), null, null));
        };
    }

    private RestResponse<TemplateInstance> save(UUID owner, UUID postId, ComposeDraft draft) {
        try {
            ComposeDraft saved = views.save(owner, postId, draft);
            return RestResponse.ok(saved(views.page(owner, postId, saved, List.of(), ""), null));
        } catch (PreconditionFailedException | ConcurrentUpdateException stale) {
            return stale(owner, postId, draft);
        } catch (InvalidDraftException invalid) {
            return invalid(owner, postId, draft, invalid);
        } catch (DomainException rejected) {
            return refused(REFUSED, owner, postId, draft, rejected.getMessage());
        }
    }

    private RestResponse<TemplateInstance> createDrafts(UUID owner, UUID postId, ComposeDraft draft,
            boolean onlyValid) {
        ComposeDraft saved;
        try {
            saved = views.save(owner, postId, draft);
        } catch (PreconditionFailedException | ConcurrentUpdateException stale) {
            return stale(owner, postId, draft);
        } catch (InvalidDraftException invalid) {
            return invalid(owner, postId, draft, invalid);
        } catch (DomainException rejected) {
            return refused(REFUSED, owner, postId, draft, rejected.getMessage());
        }
        return apply(owner, postId, saved, onlyValid);
    }

    private RestResponse<TemplateInstance> apply(UUID owner, UUID postId, ComposeDraft saved, boolean onlyValid) {
        try {
            ComposePage.Result result = views.apply(owner, postId, onlyValid);
            return RestResponse.ok(saved(views.page(owner, postId, saved, List.of(), ""), result));
        } catch (CompositionRefusedException refusal) {
            return answer(REFUSED, saved(views.page(owner, postId, saved, List.of(), ""),
                    views.blocked(currentActor.userId(), refusal.refused())));
        } catch (ConcurrentUpdateException raced) {
            return refused(CHANGED, owner, postId, saved, NOT_APPLIED + "something changed meanwhile. Try again.");
        } catch (DomainException rejected) {
            return refused(REFUSED, owner, postId, saved, NOT_APPLIED + rejected.getMessage());
        }
    }

    private RestResponse<TemplateInstance> invalid(UUID owner, UUID postId, ComposeDraft draft,
            InvalidDraftException invalid) {
        return answer(REFUSED, render(views.page(owner, postId, draft, invalid.problems(), ""), null, null));
    }

    private RestResponse<TemplateInstance> refused(int status, UUID owner, UUID postId, ComposeDraft draft,
            String message) {
        List<ComposePage.Problem> problems = List.of(new ComposePage.Problem("compose-errors", message));
        return answer(status, render(views.page(owner, postId, draft, problems, ""), null, null));
    }

    private RestResponse<TemplateInstance> stale(UUID owner, UUID postId, ComposeDraft draft) {
        List<ComposePage.Problem> problems = List.of(new ComposePage.Problem("compose-errors", STALE));
        return answer(CHANGED,
                render(views.page(owner, postId, draft, problems, ""), null, null).data("stale", true));
    }

    private static RestResponse<TemplateInstance> answer(int status, TemplateInstance page) {
        return RestResponse.ResponseBuilder.<TemplateInstance> create(status).entity(page).build();
    }

    private TemplateInstance saved(ComposePage page, ComposePage.Result result) {
        return render(page, UiNotice.COMPOSITION_SAVED.message(), result);
    }

    private TemplateInstance render(ComposePage page, String flash, ComposePage.Result result) {
        TemplateInstance rendered = compose
                .data("active", "calendar")
                .data("flash", flash)
                .data("page", page)
                .data("result", result)
                .data("stale", false);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }
}
