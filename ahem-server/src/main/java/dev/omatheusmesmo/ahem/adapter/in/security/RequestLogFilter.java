package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.concurrent.TimeUnit;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;

/**
 * Puts the request id, and after authentication the user and the credential, in the logging context of the request,
 * and writes one line per request in the {@code ahem.access} category.
 * <p>
 * The access log of Quarkus is not used, because it writes the request URI as it came: public media tokens are part
 * of the path, and OAuth codes and invitation tokens are part of the query. This line has no query and the token is
 * masked.
 */
@ApplicationScoped
public class RequestLogFilter {

    static final String REQUEST_ID_HEADER = "X-Request-Id";
    static final String CATEGORY = "ahem.access";
    static final String MESSAGE = "request completed";

    private static final Logger LOG = Logger.getLogger(CATEGORY);
    private static final int AFTER_AUTHENTICATION_PRIORITY = 160;
    private static final int MAX_PATH_LENGTH = 200;

    private final RequestIds requestIds;

    public RequestLogFilter(RequestIds requestIds) {
        this.requestIds = requestIds;
    }

    /**
     * Observes before {@link RequestGuardFilter}, which has the same route order, so that a request it refuses has
     * an id and a line as well.
     */
    void register(@Observes @Priority(1) Filters filters) {
        filters.register(this::begin, RequestGuardFilter.PRIORITY);
        filters.register(this::identify, AFTER_AUTHENTICATION_PRIORITY);
    }

    private void begin(RoutingContext context) {
        long startNanos = System.nanoTime();
        String requestId = requestIds.idOf(context.request());
        LogFields request = LogFields.of(LogField.REQUEST_ID, requestId);
        request.bind();
        context.response().putHeader(REQUEST_ID_HEADER, requestId);
        LogFields trace = traceOfRequest();
        context.addEndHandler(ended -> complete(context, request.and(trace), startNanos, ended.failed()));
        context.next();
    }

    /**
     * The span of the request, when tracing is on. It is over before the access line is written.
     */
    private static LogFields traceOfRequest() {
        return LogFields.of(LogField.TRACE_ID, LogFields.currentValue(LogField.TRACE_ID).orElse(null))
                .and(LogField.SPAN_ID, LogFields.currentValue(LogField.SPAN_ID).orElse(null));
    }

    private void identify(RoutingContext context) {
        credentialOf(context).bind();
        context.next();
    }

    private static void complete(RoutingContext context, LogFields request, long startNanos, boolean aborted) {
        String path = context.normalizedPath();
        int status = context.response().getStatusCode();
        LogFields.event("request.completed")
                .and(request)
                .and(credentialOf(context))
                .and(LogField.METHOD, context.request().method().name())
                .and(LogField.PATH, LogText.truncate(path, MAX_PATH_LENGTH))
                .and(LogField.STATUS, status)
                .and(LogField.DURATION_MS, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .and(LogField.CLIENT_ADDRESS, ClientAddressResolver.resolve(context.request()))
                .and(LogField.ABORTED, aborted ? true : null)
                .log(LOG, levelOf(path, status), MESSAGE);
    }

    private static Level levelOf(String path, int status) {
        if (status >= 500) {
            return Level.WARN;
        }
        return path.startsWith("/ui/assets/") || path.startsWith("/_static/") ? Level.DEBUG : Level.INFO;
    }

    private static LogFields credentialOf(RoutingContext context) {
        LogFields fields = LogFields.none();
        for (SecurityIdentity identity : ApiCredentialResolver.authenticatedIdentities(context)) {
            fields.and(LogField.USER_ID, identity.getAttribute(Identities.USER_ID))
                    .and(LogField.CREDENTIAL, credentialOf(context, identity));
        }
        return fields;
    }

    private static String credentialOf(RoutingContext context, SecurityIdentity identity) {
        if (identity.getAttribute(WebSessionIdentityProvider.SESSION_INFO_ATTRIBUTE) != null) {
            return "web-session";
        }
        String credential = ApiCredentialResolver.resolve(context);
        return ApiCredentialResolver.UNKNOWN.equals(credential) ? null : credential;
    }
}
