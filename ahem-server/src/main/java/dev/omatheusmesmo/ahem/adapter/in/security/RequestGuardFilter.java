package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import dev.omatheusmesmo.ahem.application.security.RequestLimitsConfig;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.RoutingContext;

/**
 * Runs before routing, authentication and the body handler on every request, so the headers it sets are present on
 * REST, UI, static, redirect and error responses alike. Strict-Transport-Security depends on the resolved request
 * scheme, which configuration cannot express, so it is set here. The other security headers are configured per path
 * in {@code quarkus.http.filter.*}.
 * <p>
 * The body check refuses an oversized request before the body handler reads it. Both use the route order of the body
 * handler, and this filter is registered first, so it runs ahead of the body handler.
 */
@ApplicationScoped
public class RequestGuardFilter {

    static final String STRICT_TRANSPORT_SECURITY = "Strict-Transport-Security";
    static final String HSTS_VALUE = "max-age=31536000";
    static final int PRIORITY = Integer.MAX_VALUE;

    private final RequestLimitsConfig limits;

    public RequestGuardFilter(RequestLimitsConfig limits) {
        this.limits = limits;
    }

    void register(@Observes Filters filters) {
        filters.register(this::guard, PRIORITY);
    }

    void guard(RoutingContext context) {
        if (WebSessionCodec.isSecureRequest(context)) {
            context.response().putHeader(STRICT_TRANSPORT_SECURITY, HSTS_VALUE);
        }
        HttpServerRequest request = context.request();
        Optional<RequestBodyLimit.Refusal> refusal = RequestBodyLimit.check(
                request.method().name(),
                request.path(),
                request.getHeader(HttpHeaders.CONTENT_LENGTH),
                request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null,
                request.version() == HttpVersion.HTTP_2,
                limits.maxBodySize().asLongValue());
        if (refusal.isPresent()) {
            refuse(context, refusal.get());
            return;
        }
        context.next();
    }

    private static void refuse(RoutingContext context, RequestBodyLimit.Refusal refusal) {
        context.response()
                .setStatusCode(refusal.status())
                .putHeader(HttpHeaders.CONTENT_TYPE, "application/problem+json")
                .putHeader(HttpHeaders.CONNECTION, "close")
                .end(problemJson(refusal, context.request().path()));
    }

    static String problemJson(RequestBodyLimit.Refusal refusal, String instance) {
        return "{\"type\":\"about:blank\",\"title\":" + quote(refusal.title())
                + ",\"status\":" + refusal.status()
                + ",\"detail\":" + quote(refusal.detail())
                + ",\"instance\":" + quote(instance) + "}";
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        out.append(String.format("\\u%04x", (int) ch));
                    } else {
                        out.append(ch);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
