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
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;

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
 * create the drafts, and the page is rendered again with what was typed.
 */
@RolesAllowed(Roles.EDITOR)
@Path("/ui/compose/{id}")
public class UiComposeResource {

    private static final String STALE = "The composition changed since you opened this page, so nothing was saved."
            + " Copy what you want to keep, then reload the page.";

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
    public TemplateInstance submit(@PathParam("id") UUID postId, @FormParam(UiCsrf.FORM_FIELD) String token,
            MultivaluedMap<String, String> form) {
        if (!csrf.valid(routingContext, token)) {
            throw new WebApplicationException(UiWebFlash.redirect("/ui/error?message=Invalid%20request", null));
        }
        UUID owner = currentActor.userId();
        ComposeDraft stored = views.draft(owner, postId);
        String action = form.getFirst("action") == null ? "preview" : form.getFirst("action");
        ComposeDraft draft;
        try {
            draft = ComposeForm.edit(ComposeForm.read(form), action);
        } catch (DomainException rejected) {
            return refused(owner, postId, stored, rejected.getMessage());
        }
        return switch (action) {
            case "save" -> save(owner, postId, draft);
            case "drafts" -> createDrafts(owner, postId, draft, false);
            case "drafts-valid" -> createDrafts(owner, postId, draft, true);
            default -> render(views.page(owner, postId, draft, List.of(), action), null, null);
        };
    }

    private TemplateInstance save(UUID owner, UUID postId, ComposeDraft draft) {
        try {
            ComposeDraft saved = views.save(owner, postId, draft);
            return render(views.page(owner, postId, saved, List.of(), ""), "Composition saved.", null);
        } catch (PreconditionFailedException | ConcurrentUpdateException stale) {
            return refused(owner, postId, draft, STALE);
        } catch (InvalidDraftException invalid) {
            return render(views.page(owner, postId, draft, invalid.problems(), ""), null, null);
        } catch (DomainException rejected) {
            return refused(owner, postId, draft, rejected.getMessage());
        }
    }

    private TemplateInstance createDrafts(UUID owner, UUID postId, ComposeDraft draft, boolean onlyValid) {
        ComposeDraft saved;
        try {
            saved = views.save(owner, postId, draft);
        } catch (PreconditionFailedException | ConcurrentUpdateException stale) {
            return refused(owner, postId, draft, STALE);
        } catch (InvalidDraftException invalid) {
            return render(views.page(owner, postId, draft, invalid.problems(), ""), null, null);
        } catch (DomainException rejected) {
            return refused(owner, postId, draft, rejected.getMessage());
        }
        return apply(owner, postId, saved, onlyValid);
    }

    private TemplateInstance apply(UUID owner, UUID postId, ComposeDraft saved, boolean onlyValid) {
        try {
            ComposePage.Result result = views.apply(owner, postId, onlyValid);
            return render(views.page(owner, postId, saved, List.of(), ""), "Composition saved.", result);
        } catch (CompositionRefusedException refusal) {
            return render(views.page(owner, postId, saved, List.of(), ""), "Composition saved.",
                    views.blocked(currentActor.userId(), refusal.refused()));
        } catch (ConcurrentUpdateException raced) {
            return refused(owner, postId, saved, NOT_APPLIED + "something changed meanwhile. Try again.");
        } catch (DomainException rejected) {
            return refused(owner, postId, saved, NOT_APPLIED + rejected.getMessage());
        }
    }

    private TemplateInstance refused(UUID owner, UUID postId, ComposeDraft draft, String message) {
        List<ComposePage.Problem> problems = List.of(new ComposePage.Problem("compose-errors", message));
        return render(views.page(owner, postId, draft, problems, ""), null, null);
    }

    private TemplateInstance render(ComposePage page, String flash, ComposePage.Result result) {
        TemplateInstance rendered = compose
                .data("active", "calendar")
                .data("flash", flash)
                .data("page", page)
                .data("result", result);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }
}
