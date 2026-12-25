package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import dev.omatheusmesmo.ahem.adapter.in.problem.ErrorPages;
import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import dev.omatheusmesmo.ahem.application.media.MediaUploads;
import dev.omatheusmesmo.ahem.application.security.RequestLimitsConfig;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.runtime.configuration.MemorySize;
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
    private final JqMapper json;
    private final MemorySize uploadLimit;
    private final ErrorPages pages;
    private final MediaUploads uploads;

    public RequestGuardFilter(RequestLimitsConfig limits, JqMapper json,
            @ConfigProperty(name = "quarkus.http.limits.max-body-size") MemorySize uploadLimit,
            ErrorPages pages, MediaUploads uploads) {
        this.uploads = uploads;
        this.pages = pages;
        this.limits = limits;
        this.json = json;
        this.uploadLimit = uploadLimit;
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
                limits.maxBodySize().asLongValue(),
                uploads::isValid)
                .or(() -> RequestBodyLimit.checkUpload(request.method().name(), request.path(),
                        request.getHeader(HttpHeaders.CONTENT_LENGTH), uploadLimit.asLongValue(), uploads::isValid));
        if (refusal.isPresent()) {
            refuse(context, refusal.get());
            return;
        }
        context.next();
    }

    private void refuse(RoutingContext context, RequestBodyLimit.Refusal refusal) {
        if (context.normalizedPath().startsWith("/ui/")) {
            context.response().putHeader(HttpHeaders.CONNECTION, "close");
            pages.reject(context, refusal.status(), refusal.title(), refusal.detail(), null);
            return;
        }
        context.response()
                .setStatusCode(refusal.status())
                .putHeader(HttpHeaders.CONTENT_TYPE, "application/problem+json")
                .putHeader(HttpHeaders.CONNECTION, "close")
                .end(problemJson(refusal, context.request().path()));
    }

    String problemJson(RequestBodyLimit.Refusal refusal, String instance) {
        return json.toJson(ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, refusal.title(), refusal.status(),
                refusal.detail(), instance, null));
    }
}
