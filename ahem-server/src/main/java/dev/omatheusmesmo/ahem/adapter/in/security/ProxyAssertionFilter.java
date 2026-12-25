package dev.omatheusmesmo.ahem.adapter.in.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyAssertionResult;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyAssertionService;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyAssertionSettings;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyIdentity;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.Context;
import io.vertx.ext.web.RoutingContext;

/**
 * Refuses a request to a protected path that carries no valid proxy assertion, before any rate limit budget is spent
 * and before any credential is read. It is not registered at all while verification is off.
 * <p>
 * A cached key is verified on the event loop. When a key has to be fetched the request waits, which Quarkus allows
 * because it keeps every request paused until a handler reads it, and then continues on its own context.
 */
@ApplicationScoped
public class ProxyAssertionFilter {

    static final int PRIORITY = RateLimitFilter.PRE_AUTHENTICATION_PRIORITY + 1000;
    static final String HEADER = "Cf-Access-Jwt-Assertion";

    static final String REFUSED_MESSAGE = "This request did not come through the identity-aware proxy with a valid"
            + " assertion, so it was refused. Open this site through its public address. If you operate this server,"
            + " the log says why.";
    static final String UNAVAILABLE_MESSAGE = "The server cannot verify requests from the identity-aware proxy right"
            + " now, so it refuses them. Try again in a minute. If you operate this server, the log says why.";

    private static final String IDENTITY = "ahem.proxy-assertion.identity";
    private static final Duration WARNING_INTERVAL = Duration.ofMinutes(1);
    private static final long RETRY_AFTER_SECONDS = 30;
    private static final int MAX_LOGGED_PATH = 120;
    private static final Logger LOG = Logger.getLogger(ProxyAssertionFilter.class);

    private final ProxyAssertionSettings settings;
    private final ProxyAssertionService assertions;
    private final JqMapper json;
    private final Template page;
    private final Clock clock;
    private final Map<ProxyAssertionResult.Reason, Instant> warned = new EnumMap<>(ProxyAssertionResult.Reason.class);

    ProxyAssertionFilter(ProxyAssertionSettings settings, ProxyAssertionService assertions, JqMapper json,
            @Location("ui/refused.html") Template page, Clock clock) {
        this.settings = settings;
        this.assertions = assertions;
        this.json = json;
        this.page = page;
        this.clock = clock;
    }

    /**
     * The verified proxy identity of this request, empty when its path is not protected.
     */
    public static Optional<ProxyIdentity> identity(RoutingContext context) {
        return Optional.ofNullable(context.get(IDENTITY));
    }

    void register(@Observes Filters filters) {
        if (settings.enabled()) {
            filters.register(this::check, PRIORITY);
        }
    }

    private void check(RoutingContext context) {
        if (!settings.paths().matches(context.normalizedPath())) {
            context.next();
            return;
        }
        CompletableFuture<ProxyAssertionResult> result = assertions.authenticate(context.request().getHeader(HEADER));
        if (result.isDone()) {
            proceed(context, result.join());
            return;
        }
        Context origin = context.vertx().getOrCreateContext();
        result.whenComplete((decision, failure) -> origin.runOnContext(ignored -> {
            if (failure != null) {
                context.fail(failure);
            } else {
                proceed(context, decision);
            }
        }));
    }

    private void proceed(RoutingContext context, ProxyAssertionResult result) {
        switch (result) {
            case ProxyAssertionResult.Accepted accepted -> {
                context.put(IDENTITY, accepted.identity());
                context.next();
            }
            case ProxyAssertionResult.Rejected rejected -> refuse(context, rejected);
        }
    }

    private void refuse(RoutingContext context, ProxyAssertionResult.Rejected rejected) {
        log(context.normalizedPath(), rejected);
        if (context.response().ended() || context.response().closed()) {
            return;
        }
        boolean unavailable = rejected.reason() == ProxyAssertionResult.Reason.KEYS_UNAVAILABLE;
        int status = unavailable ? 503 : 403;
        String message = unavailable ? UNAVAILABLE_MESSAGE : REFUSED_MESSAGE;
        context.response().setStatusCode(status);
        if (unavailable) {
            context.response().putHeader("Retry-After", Long.toString(RETRY_AFTER_SECONDS));
        }
        String path = context.normalizedPath();
        ProblemType type = unavailable ? ProblemType.PROXY_ASSERTION_UNAVAILABLE : ProblemType.PROXY_ASSERTION_REFUSED;
        ProblemDocument problem = ProblemDocument.logged(type, message, path);
        if (isBrowserPath(path)) {
            context.response().putHeader("Content-Type", "text/html;charset=UTF-8")
                    .end(page.data("message", message).data("errorId", problem.errorId()).render());
            return;
        }
        context.response().putHeader("Content-Type", "application/problem+json").end(json.toJson(problem));
    }

    private static boolean isBrowserPath(String path) {
        return path.equals("/ui") || path.startsWith("/ui/") || path.startsWith("/oauth/authorize");
    }

    /**
     * Refusals reach anyone who can reach the origin, so each reason warns once a minute and the rest is debug.
     */
    private void log(String path, ProxyAssertionResult.Rejected rejected) {
        String where = path.startsWith("/public/media/") ? "/public/media/" : printable(LogText.maskUploadTicket(path));
        String hint = rejected.reason() == ProxyAssertionResult.Reason.MISSING
                ? ": check the Access application for this path"
                : "";
        Logger.Level level = firstInInterval(rejected.reason()) ? Logger.Level.WARN : Logger.Level.DEBUG;
        LOG.logf(level, "Proxy assertion refused: %s%s (path %s, key id '%s')", rejected.reason().description(), hint,
                where, rejected.keyId());
    }

    private static String printable(String path) {
        StringBuilder clean = new StringBuilder();
        path.chars().limit(MAX_LOGGED_PATH)
                .forEach(point -> clean.append(point > 0x20 && point < 0x7f ? (char) point : '?'));
        return clean.toString();
    }

    private synchronized boolean firstInInterval(ProxyAssertionResult.Reason reason) {
        Instant now = clock.instant();
        Instant last = warned.get(reason);
        if (last != null && now.isBefore(last.plus(WARNING_INTERVAL))) {
            return false;
        }
        warned.put(reason, now);
        return true;
    }
}
