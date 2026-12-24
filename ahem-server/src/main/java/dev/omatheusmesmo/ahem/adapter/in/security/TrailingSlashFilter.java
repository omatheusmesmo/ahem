package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.RoutingContext;

/**
 * Gives every route one spelling. The path policy and the resources of Quarkus answer {@code /a/} like {@code /a},
 * while the filters and the per-path headers of Ahem compare exact paths, so a trailing slash used to reach a
 * sign-in or token endpoint without its rate limit and without its headers. No route of Ahem ends in a slash:
 * a read of such a path is redirected to the path without it, and anything else is not found. This runs before
 * authentication, the rate limits and the body handler.
 */
@ApplicationScoped
public class TrailingSlashFilter {

    static final int PRIORITY = RequestGuardFilter.PRIORITY - 1;

    private static final String ROOT = "/";
    private static final String DEV_TOOLS_PREFIX = "/q/";
    private static final String TITLE = "Not Found";
    private static final String DETAIL = "No path of this server ends in a slash.";

    private final JqMapper json;

    TrailingSlashFilter(JqMapper json) {
        this.json = json;
    }

    void register(@Observes Filters filters) {
        filters.register(this::canonical, PRIORITY);
    }

    void canonical(RoutingContext context) {
        String path = context.normalizedPath();
        if (ROOT.equals(path) || !path.endsWith(ROOT) || isDevTool(path)) {
            context.next();
            return;
        }
        HttpMethod method = context.request().method();
        boolean read = HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method);
        if (read && path.indexOf('\\') < 0) {
            context.response()
                    .setStatusCode(308)
                    .putHeader(HttpHeaders.LOCATION, withoutTrailingSlashes(path, context.request().query()))
                    .end();
            return;
        }
        context.response()
                .setStatusCode(404)
                .putHeader(HttpHeaders.CONTENT_TYPE, "application/problem+json")
                .end(json.toJson(ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, TITLE, 404, DETAIL, path, null)));
    }

    /**
     * The same path without its trailing slashes, as a target on this server. It starts with exactly one slash, so
     * a browser never reads it as the name of another host.
     */
    static String withoutTrailingSlashes(String path, String query) {
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') {
            end--;
        }
        int start = 0;
        while (start + 1 < end && path.charAt(start + 1) == '/') {
            start++;
        }
        String target = path.substring(start, end);
        return query == null || query.isEmpty() ? target : target + "?" + query;
    }

    private static boolean isDevTool(String path) {
        return LaunchMode.current() == LaunchMode.DEVELOPMENT && path.startsWith(DEV_TOOLS_PREFIX);
    }
}
