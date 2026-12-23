package dev.omatheusmesmo.ahem.adapter.out.network;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.ws.rs.Path;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import io.quarkus.rest.client.reactive.Url;

/**
 * Writes one line in the {@code ahem.outbound} category for every answer to a call to another service. The path is
 * the template of the client method. A method that gets its whole address at run time has none, and that address can
 * hold a secret (a signed upload, a chat webhook), so only its host is written.
 * <p>
 * The answer arrives on an event loop thread, which does not have the context fields of the caller. They are copied
 * when the request leaves.
 */
public class OutboundRequestLoggingFilter implements ClientRequestFilter, ClientResponseFilter {

    static final String CATEGORY = "ahem.outbound";
    static final String RUNTIME_ADDRESS = "{url}";

    private static final Logger LOG = Logger.getLogger(CATEGORY);
    private static final String START_NANOS = OutboundRequestLoggingFilter.class.getName() + ".startNanos";
    private static final String CALLER_FIELDS = OutboundRequestLoggingFilter.class.getName() + ".callerFields";
    private static final String INVOKED_METHOD = "org.eclipse.microprofile.rest.client.invokedMethod";
    private static final List<String> RATE_LIMIT_HEADERS = List.of("retry-after", "x-rate-limit-limit",
            "x-rate-limit-remaining", "x-rate-limit-reset", "x-app-limit-24hour-remaining",
            "x-user-limit-24hour-remaining", "x-app-usage");
    private static final List<String> REQUEST_ID_HEADERS = List.of("x-transaction-id", "x-li-uuid", "x-fb-trace-id");
    private static final int MAX_HEADER_LENGTH = 100;

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.setProperty(START_NANOS, System.nanoTime());
        requestContext.setProperty(CALLER_FIELDS, LogFields.current());
    }

    @Override
    public void filter(ClientRequestContext requestContext, ClientResponseContext responseContext) {
        int status = responseContext.getStatus();
        LogFields fields = LogFields.none();
        if (requestContext.getProperty(CALLER_FIELDS) instanceof LogFields callerFields) {
            fields.and(callerFields);
        }
        if (requestContext.getProperty(START_NANOS) instanceof Long startNanos) {
            fields.and(LogField.DURATION_MS, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
        }
        fields.and(LogField.EVENT, "outbound.completed")
                .and(LogField.METHOD, requestContext.getMethod())
                .and(LogField.HOST, requestContext.getUri().getHost())
                .and(LogField.PATH, pathTemplate(requestContext))
                .and(LogField.STATUS, status)
                .and(LogField.RATE_LIMIT, rateLimit(responseContext))
                .and(LogField.PROVIDER_REQUEST_ID, REQUEST_ID_HEADERS.stream()
                        .map(name -> header(responseContext, name))
                        .flatMap(Stream::ofNullable)
                        .findFirst().orElse(null))
                .log(LOG, status >= 400 ? Level.WARN : Level.INFO, "outbound call completed");
    }

    private static String rateLimit(ClientResponseContext responseContext) {
        String limits = RATE_LIMIT_HEADERS.stream()
                .filter(name -> header(responseContext, name) != null)
                .map(name -> name + "=" + header(responseContext, name))
                .collect(Collectors.joining(" "));
        return limits.isEmpty() ? null : limits;
    }

    private static String header(ClientResponseContext responseContext, String name) {
        String value = responseContext.getHeaderString(name);
        return value == null || value.isBlank() ? null : LogText.truncate(value, MAX_HEADER_LENGTH);
    }

    static String pathTemplate(ClientRequestContext requestContext) {
        if (!(requestContext.getProperty(INVOKED_METHOD) instanceof Method method) || hasRuntimeAddress(method)) {
            return RUNTIME_ADDRESS;
        }
        String template = joinPaths(pathValue(method.getDeclaringClass().getAnnotation(Path.class)),
                pathValue(method.getAnnotation(Path.class)));
        return template.isEmpty() ? "/" : template;
    }

    private static boolean hasRuntimeAddress(Method method) {
        for (Annotation[] annotations : method.getParameterAnnotations()) {
            for (Annotation annotation : annotations) {
                if (annotation instanceof Url) {
                    return true;
                }
            }
        }
        return false;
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
}
