package dev.omatheusmesmo.ahem.mcp;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;

@ApplicationScoped
public class McpAuthFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String PROBLEM_JSON = "application/problem+json";

    void register(@Observes Filters filters) {
        filters.register(McpAuthFilter::requireBearer, 100);
    }

    private static void requireBearer(RoutingContext context) {
        String path = context.normalizedPath();
        if (!isMcpPath(path)) {
            context.next();
            return;
        }
        String header = context.request().getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX) || header.length() <= BEARER_PREFIX.length()) {
            reject(context, path);
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty() || !token.startsWith("ahm_")) {
            reject(context, path);
            return;
        }
        context.next();
    }

    private static boolean isMcpPath(String path) {
        return "/mcp".equals(path) || path.startsWith("/mcp/");
    }

    private static void reject(RoutingContext context, String instance) {
        String body = "{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,"
                + "\"detail\":\"A valid Bearer ahm_... API key is required\",\"instance\":\"" + instance + "\"}";
        context.response()
                .setStatusCode(401)
                .putHeader("Content-Type", PROBLEM_JSON)
                .putHeader("WWW-Authenticate", "Bearer")
                .end(body);
    }
}
