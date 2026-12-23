package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.MediaType;

import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.server.ServerResponseFilter;

import dev.omatheusmesmo.ahem.adapter.in.problem.ErrorPage;
import dev.omatheusmesmo.ahem.adapter.in.problem.ErrorPages;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.runtime.BlockingOperationControl;
import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.ext.web.RoutingContext;

/**
 * Turns every problem under {@code /ui/} into a page. The exception mappers have already given it an
 * {@code errorId} and written the log line. A signed-in user gets the site layout for a refused request; an
 * anonymous visitor, a server error, a refusal made on an I/O thread (such as a role check), where the layout
 * cannot query the database, and a layout that cannot be rendered get the standalone card.
 */
@ApplicationScoped
public class UiErrorPageFilter {

    private static final Logger LOG = Logger.getLogger(UiErrorPageFilter.class);
    private static final int SERVER_ERROR = 500;
    private static final String RELOAD = "reload";

    private final ErrorPages pages;
    private final Template signedIn;
    private final SecurityIdentity identity;
    private final RoutingContext routingContext;
    private final UiCsrf csrf;

    UiErrorPageFilter(ErrorPages pages, @Location("ui/error-signed-in.html") Template signedIn,
            SecurityIdentity identity, RoutingContext routingContext, UiCsrf csrf) {
        this.pages = pages;
        this.signedIn = signedIn;
        this.identity = identity;
        this.routingContext = routingContext;
        this.csrf = csrf;
    }

    @ServerResponseFilter
    public void render(ContainerRequestContext request, ContainerResponseContext response) {
        String path = request.getUriInfo().getPath();
        if (!(path.startsWith("/ui/") || path.startsWith("ui/"))
                || !(response.getEntity() instanceof HttpProblem problem)) {
            return;
        }
        Object reload = problem.getParameters().get(RELOAD);
        ErrorPage page = ErrorPage.of(String.valueOf(problem.getType()), problem.getStatusCode(),
                problem.getDetail(), String.valueOf(problem.getParameters().get("errorId")),
                reload == null ? null : reload.toString());
        response.setEntity(html(page), null, MediaType.TEXT_HTML_TYPE);
    }

    private String html(ErrorPage page) {
        if (page.status() < SERVER_ERROR && !identity.isAnonymous() && BlockingOperationControl.isBlockingAllowed()) {
            try {
                String token = csrf.token(routingContext);
                if (!token.isEmpty()) {
                    return signedIn.data("page", page).data("csrfToken", token).render();
                }
            } catch (RuntimeException unrenderable) {
                LOG.warnf(unrenderable, "The error page for errorId=%s is shown without the site layout",
                        page.errorId());
            }
        }
        return pages.render(page);
    }
}
