package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitResponseWriter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitService;
import io.quarkiverse.bucket4j.runtime.RateLimitException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;

/**
 * Answers the refusals of the {@code @RateLimited} annotation with the project's problem document, so the
 * Bucket4j extension's bare 429 is never sent. The priority is higher than the extension's mapper.
 */
@Provider
@Priority(1)
public class RateLimitExceptionMapper extends ExceptionMapperBase<RateLimitException> {

    private static final long MILLIS_PER_SECOND = 1_000L;
    private static final String UNNAMED_SURFACE = "annotated";

    private final CurrentVertxRequest currentRequest;
    private final RateLimitService limits;

    @Inject
    public RateLimitExceptionMapper(PostProcessorsRegistry postProcessors, CurrentVertxRequest currentRequest,
            RateLimitService limits) {
        super(postProcessors);
        this.currentRequest = currentRequest;
        this.limits = limits;
    }

    @Override
    protected HttpProblem toProblem(RateLimitException exception) {
        long seconds = retryAfterSeconds(exception);
        RoutingContext context = currentRequest.getCurrent();
        if (context == null) {
            return problem(UNNAMED_SURFACE, seconds, null);
        }
        String path = context.normalizedPath();
        String surface = bucketFor(path);
        limits.auditRefusal(surface, "api", ClientAddressResolver.resolve(context.request()));
        return problem(surface, seconds, path);
    }

    private static HttpProblem problem(String surface, long seconds, String path) {
        HttpProblem.Builder builder = HttpProblem.builder()
                .withStatus(429)
                .withTitle("Too Many Requests")
                .withDetail(RateLimitResponseWriter.detail(surface, seconds))
                .withHeader("Retry-After", seconds);
        if (path != null) {
            builder.withInstance(UriBuilder.fromPath(path).build());
        }
        return builder.build();
    }

    private static String bucketFor(String path) {
        if (path.startsWith("/oauth/callback/")) {
            return RateLimitBuckets.OAUTH_CALLBACK;
        }
        if (path.endsWith("/oauth-authorization-server")) {
            return RateLimitBuckets.OAUTH_METADATA;
        }
        return UNNAMED_SURFACE;
    }

    private static long retryAfterSeconds(RateLimitException exception) {
        return Math.max(1L, (exception.getWaitTimeInMilliSeconds() + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND);
    }
}
