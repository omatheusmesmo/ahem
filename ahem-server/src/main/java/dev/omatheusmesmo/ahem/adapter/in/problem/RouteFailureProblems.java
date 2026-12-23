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
 * authentication failures to the challenge of the mechanism. Web UI paths are left to Quarkus.
 */
@ApplicationScoped
public class RouteFailureProblems {

    private static final int ORDER = Integer.MAX_VALUE - 1;
    private static final int CLIENT_ERROR = 400;
    private static final int FORBIDDEN = 403;
    private static final int INTERNAL_ERROR = 500;
    private static final int UNAVAILABLE = 503;

    private final JqMapper json;

    public RouteFailureProblems(JqMapper json) {
        this.json = json;
    }

    void register(@Observes Router router) {
        router.route().order(ORDER).failureHandler(this::answer);
    }

    private void answer(RoutingContext context) {
        Throwable failure = context.failure();
        String path = context.normalizedPath();
        if (failure instanceof AuthenticationException || failure instanceof UnauthorizedException
                || path.startsWith("/ui/") || context.response().ended() || context.response().headWritten()) {
            context.next();
            return;
        }
        int status = status(context, failure);
        String title = Optional.ofNullable(Response.Status.fromStatusCode(status))
                .map(Response.Status::getReasonPhrase)
                .orElse("Request failed");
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
