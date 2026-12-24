package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitResponseWriter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitService;

/** The answer of every web form that needs a password hash while the hasher is full: retry, nothing was changed. */
@ApplicationScoped
class PasswordHashBusyPage {

    private static final long RETRY_AFTER_SECONDS = 5L;

    private final RateLimitService limits;
    private final RateLimitResponseWriter writer;

    PasswordHashBusyPage(RateLimitService limits, RateLimitResponseWriter writer) {
        this.limits = limits;
        this.writer = writer;
    }

    Response response(String clientAddress) {
        limits.auditRefusal(RateLimitBuckets.PASSWORD_HASH, "web", clientAddress);
        return Response.status(Response.Status.TOO_MANY_REQUESTS)
                .header("Retry-After", RETRY_AFTER_SECONDS)
                .type(MediaType.TEXT_HTML)
                .entity(writer.uiPage(RateLimitBuckets.PASSWORD_HASH, RETRY_AFTER_SECONDS))
                .build();
    }
}
