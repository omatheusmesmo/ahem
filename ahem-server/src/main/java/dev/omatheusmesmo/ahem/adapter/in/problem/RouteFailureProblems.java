package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.ws.rs.core.Response;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.security.AuthenticationException;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.UnauthorizedException;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;

/**
 * Answers the failures that never reach a REST resource, such as a refusal of the path policy, which
 * Quarkus would answer with an empty body. It runs after every other failure handler and leaves
 * authentication failures to the challenge of the mechanism. Under {@code /ui/} the answer is an HTML page,
 * also for an address that no route serves.
 */
@ApplicationScoped
public class RouteFailureProblems {

    private static final int ORDER = Integer.MAX_VALUE - 1;
    private static final int CLIENT_ERROR = 400;
    private static final String UI_PATHS = "/ui/*";
    private static final int FORBIDDEN = 403;
    private static final int NOT_FOUND = 404;
    private static final int INTERNAL_ERROR = 500;
    private static final int UNAVAILABLE = 503;

    private final JqMapper json;

    private final ErrorPages pages;

    public RouteFailureProblems(JqMapper json, ErrorPages pages) {
        this.json = json;
        this.pages = pages;
    }

    void register(@Observes Router router) {
        router.route().order(ORDER).failureHandler(this::answer);
        router.route(UI_PATHS).order(ORDER).handler(context -> pages.reject(context, NOT_FOUND,
                Response.Status.NOT_FOUND.getReasonPhrase(), null, null));
    }

    private void answer(RoutingContext context) {
        Throwable failure = context.failure();
        String path = context.normalizedPath();
        if (failure instanceof AuthenticationException || failure instanceof UnauthorizedException
                || context.response().ended() || context.response().headWritten()) {
            context.next();
            return;
        }
        int status = status(context, failure);
        String title = Optional.ofNullable(Response.Status.fromStatusCode(status))
                .map(Response.Status::getReasonPhrase)
                .orElse("Request failed");
        if (path.startsWith("/ui/")) {
            pages.reject(context, status, title, null, failure);
            return;
        }
        String detail = status == INTERNAL_ERROR ? ErrorIdPostProcessor.UNEXPECTED : null;
        ProblemDocument problem = ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, title, status, detail, path,
                failure);
        context.response()
                .setStatusCode(status)
                .putHeader("Content-Type", "application/problem+json")
                .end(json.toJson(problem));
    }

    private static int status(RoutingContext context, Throwable failure) {
        if (failure instanceof ForbiddenException) {
            return FORBIDDEN;
        }
        if (failure instanceof RejectedExecutionException) {
            return UNAVAILABLE;
        }
        return context.statusCode() >= CLIENT_ERROR ? context.statusCode() : INTERNAL_ERROR;
    }
}
