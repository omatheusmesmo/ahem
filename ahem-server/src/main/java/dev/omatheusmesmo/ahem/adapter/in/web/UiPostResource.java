package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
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
import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import dev.omatheusmesmo.ahem.application.web.ComposePage;
import dev.omatheusmesmo.ahem.application.web.InvalidDraftException;
import dev.omatheusmesmo.ahem.application.web.NewPostForm;
import dev.omatheusmesmo.ahem.application.web.NewPostPage;
import dev.omatheusmesmo.ahem.application.web.NewPostUiService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.EDITOR)
@Path("/ui/posts")
public class UiPostResource {

    private static final int UNPROCESSABLE = 422;

    private final Template newPost;
    private final NewPostUiService views;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final CurrentActor currentActor;

    UiPostResource(@Location("ui/post-new.html") Template newPost, NewPostUiService views, UiCsrf csrf,
            RoutingContext routingContext, CurrentActor currentActor) {
        this.newPost = newPost;
        this.views = views;
        this.csrf = csrf;
        this.routingContext = routingContext;
        this.currentActor = currentActor;
    }

    @GET
    @Path("new")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance form(@QueryParam("series") String series, @QueryParam("date") String date) {
        return render(views.blank(currentActor.userId(), series, date));
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response create(
            @FormParam(UiCsrf.FORM_FIELD) String token,
            @FormParam("title") String title,
            @FormParam("plannedDate") String plannedDate,
            @FormParam("series") String series,
            @FormParam("seriesName") String seriesName,
            @FormParam("timezone") String timezone) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        UUID owner = currentActor.userId();
        NewPostForm form = new NewPostForm(title, plannedDate, series, seriesName, timezone);
        try {
            Post post = views.create(owner, form);
            return UiWebFlash.redirect("/ui/compose/" + post.id(), null);
        } catch (InvalidDraftException invalid) {
            return rejected(owner, form, invalid.problems());
        } catch (DuplicateResourceException raced) {
            return rejected(owner, form, "post-title", "Something else was created at the same time. Try again.");
        } catch (DomainException refused) {
            return rejected(owner, form, "series-zone", refused.getMessage());
        }
    }

    private Response rejected(UUID owner, NewPostForm form, String anchor, String message) {
        return rejected(owner, form, List.of(new ComposePage.Problem(anchor, message)));
    }

    private Response rejected(UUID owner, NewPostForm form, List<ComposePage.Problem> problems) {
        return Response.status(UNPROCESSABLE).entity(render(views.rejected(owner, form, problems))).build();
    }

    private TemplateInstance render(NewPostPage page) {
        TemplateInstance rendered = newPost
                .data("active", "new-post")
                .data("flash", null)
                .data("page", page);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }
}
