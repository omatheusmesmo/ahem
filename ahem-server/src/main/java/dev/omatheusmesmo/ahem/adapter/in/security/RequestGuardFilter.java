package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;

/**
 * Runs before routing, authentication and the body handler on every request, so the headers it sets
 * are present on REST, UI, static, redirect and error responses alike. Strict-Transport-Security is set
 * here because it depends on the resolved request scheme, which configuration cannot express. The other
 * security headers are configured per path in {@code quarkus.http.filter.*}.
 */
@ApplicationScoped
public class RequestGuardFilter {

    static final String STRICT_TRANSPORT_SECURITY = "Strict-Transport-Security";
    static final String HSTS_VALUE = "max-age=31536000";
    static final int PRIORITY = Integer.MAX_VALUE;

    void register(@Observes Filters filters) {
        filters.register(this::guard, PRIORITY);
    }

    void guard(RoutingContext context) {
        if (WebSessionCodec.isSecureRequest(context)) {
            context.response().putHeader(STRICT_TRANSPORT_SECURITY, HSTS_VALUE);
        }
        context.next();
    }
}
