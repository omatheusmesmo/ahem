package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

/**
 * Writes the 429 of a refused request. Refusals from a route filter have no REST resource or exception mapper
 * around them, so this class writes them directly. API and OAuth paths get an RFC 9457 problem document, and
 * UI paths get an anonymous page in the site style with the same explanation. Both name the limited surface and carry
 * {@code Retry-After}.
 */
@ApplicationScoped
public class RateLimitResponseWriter {

    private static final String PROBLEM_TYPE = "about:blank";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String HTML = "text/html;charset=UTF-8";
    private static final String UI_PREFIX = "/ui/";
    private static final String TITLE = "Too Many Requests";

    private final JqMapper json;
    private final Template page;

    @Inject
    RateLimitResponseWriter(JqMapper json, @Location("ui/rate-limited.html") Template page) {
        this.json = json;
        this.page = page;
    }

    /**
     * The sentence that says which surface refused the request and when to retry. It is the problem
     * {@code detail} and the sentence of the UI page.
     */
    public static String detail(String surface, long retryAfterSeconds) {
        long seconds = retryAfterSeconds(retryAfterSeconds);
        return summary(surface) + " Retry after " + seconds + (seconds == 1 ? " second." : " seconds.");
    }

    /**
     * The HTML page for a refused UI request. It is the anonymous page style, not the authenticated layout, so a
     * refusal never runs the layout's database lookups. Routes that answer with a JAX-RS
     * {@code Response} use this too, so every refused UI page looks the same.
     */
    public String uiPage(String surface, long retryAfterSeconds) {
        return uiMessagePage(summary(surface), retryAfterSeconds);
    }

    /**
     * The same page with a message chosen by the caller, for a refusal whose wording is part of its contract.
     */
    public String uiMessagePage(String message, long retryAfterSeconds) {
        return page.data("message", message)
                .data("retryAfterSeconds", retryAfterSeconds(retryAfterSeconds))
                .render();
    }

    /**
     * Writes the refusal of a request, as the filter that refused it names the bucket.
     *
     * @param surface the bucket name, which names the limited surface in the response
     */
    void reject(RoutingContext context, String surface, long retryAfterSeconds) {
        if (context.response().ended() || context.response().headWritten()) {
            return;
        }
        String path = context.normalizedPath();
        long seconds = retryAfterSeconds(retryAfterSeconds);
        context.response()
                .setStatusCode(429)
                .putHeader("Retry-After", Long.toString(seconds));
        if (path.startsWith(UI_PREFIX)) {
            context.response().putHeader("Content-Type", HTML).end(uiPage(surface, seconds));
            return;
        }
        Problem problem = new Problem(PROBLEM_TYPE, 429, TITLE, detail(surface, seconds), path);
        context.response().putHeader("Content-Type", PROBLEM_JSON).end(json.toJson(problem));
    }

    private static String summary(String surface) {
        return "Too many requests to the " + surface + " surface.";
    }

    private static long retryAfterSeconds(long seconds) {
        return Math.max(1L, seconds);
    }

    @JqMapped
    @RegisterForReflection
    record Problem(String type, int status, String title, String detail, String instance) {
    }
}
