package dev.omatheusmesmo.ahem.adapter.out.network;

import java.lang.reflect.Method;
import java.net.URI;

import jakarta.ws.rs.Path;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;

import org.jboss.logging.Logger;

/**
 * Logs outbound HTTP requests at {@code DEBUG} with method, host, path template, status, and
 * duration in milliseconds, without query strings, headers, or bodies.
 */
public class OutboundRequestLoggingFilter implements ClientRequestFilter, ClientResponseFilter {

    private static final Logger LOG = Logger.getLogger(OutboundRequestLoggingFilter.class);
    private static final String START_NANOS = OutboundRequestLoggingFilter.class.getName() + ".startNanos";
    private static final String INVOKED_METHOD = "org.eclipse.microprofile.rest.client.invokedMethod";

    @Override
    public void filter(ClientRequestContext requestContext) {
        if (LOG.isDebugEnabled()) {
            requestContext.setProperty(START_NANOS, System.nanoTime());
        }
    }

    @Override
    public void filter(ClientRequestContext requestContext, ClientResponseContext responseContext) {
        if (!LOG.isDebugEnabled()) {
            return;
        }
        long durationMs = 0L;
        Object started = requestContext.getProperty(START_NANOS);
        if (started instanceof Long startNanos) {
            durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        }
        URI uri = requestContext.getUri();
        String host = uri != null && uri.getHost() != null ? uri.getHost() : "unknown";
        String path = pathTemplate(requestContext, uri);
        LOG.debugf("Outbound HTTP %s host=%s path=%s status=%d durationMs=%d",
                requestContext.getMethod(), host, path, responseContext.getStatus(), durationMs);
    }

    static String pathTemplate(ClientRequestContext requestContext, URI uri) {
        Object invoked = requestContext.getProperty(INVOKED_METHOD);
        if (invoked instanceof Method method) {
            String classPath = pathValue(method.getDeclaringClass().getAnnotation(Path.class));
            String methodPath = pathValue(method.getAnnotation(Path.class));
            String combined = joinPaths(classPath, methodPath);
            if (!combined.isEmpty()) {
                return combined;
            }
        }
        if (uri == null || uri.getPath() == null || uri.getPath().isEmpty()) {
            return "/";
        }
        return redactMediaPath(uri.getPath());
    }

    private static String pathValue(Path annotation) {
        return annotation == null ? "" : annotation.value();
    }

    private static String joinPaths(String base, String sub) {
        String cleanBase = base == null ? "" : base.strip();
        String cleanSub = sub == null ? "" : sub.strip();
        if (cleanBase.isEmpty() && cleanSub.isEmpty()) {
            return "";
        }
        if (cleanBase.isEmpty()) {
            return cleanSub.startsWith("/") ? cleanSub : "/" + cleanSub;
        }
        String normalizedBase = cleanBase.startsWith("/") ? cleanBase : "/" + cleanBase;
        if (cleanSub.isEmpty()) {
            return normalizedBase;
        }
        while (normalizedBase.endsWith("/")) {
            normalizedBase = normalizedBase.substring(0, normalizedBase.length() - 1);
        }
        String normalizedSub = cleanSub.startsWith("/") ? cleanSub : "/" + cleanSub;
        return normalizedBase + normalizedSub;
    }

    private static String redactMediaPath(String path) {
        return path.replaceAll("(?i)(/public/media/)[^/?\\s]+", "$1[redacted]");
    }
}
