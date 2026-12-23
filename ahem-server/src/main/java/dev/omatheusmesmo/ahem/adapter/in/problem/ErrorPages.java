package dev.omatheusmesmo.ahem.adapter.in.problem;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.vertx.core.http.HttpHeaders;
import io.vertx.ext.web.RoutingContext;

/**
 * Renders the standalone error card of the web UI. It does not use the site layout, which queries the
 * database and shows data of the signed-in user, so it is safe for anonymous visitors and when the database
 * is the thing that failed.
 */
@ApplicationScoped
public class ErrorPages {

    public static final String HTML = "text/html;charset=UTF-8";

    private final Template card;

    ErrorPages(@Location("ui/error.html") Template card) {
        this.card = card;
    }

    public String render(ErrorPage page) {
        return card.data("page", page).render();
    }

    /**
     * Logs a failure that no exception mapper sees and answers it with the card.
     */
    public void reject(RoutingContext context, int status, String title, String detail, Throwable cause) {
        ProblemDocument problem = ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, title, status, detail,
                context.normalizedPath(), cause);
        context.response()
                .setStatusCode(status)
                .putHeader(HttpHeaders.CONTENT_TYPE, HTML)
                .end(render(ErrorPage.of(problem.type(), status, null, problem.errorId(), null)));
    }
}
