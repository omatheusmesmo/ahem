package dev.omatheusmesmo.ahem.mcp;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
public class McpAuthFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String API_KEY_PREFIX = "ahm_";
    private static final String OAUTH_TOKEN_PREFIX = "aht_";
    private static final String PROBLEM_JSON = "application/problem+json";

    private static final Logger LOG = Logger.getLogger("dev.omatheusmesmo.ahem.problem");
    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\p{Cntrl}\\u2028\\u2029\"]");

    private final McpProtectedResourceMetadata metadata;

    private final JsonMapper json;

    public McpAuthFilter(McpProtectedResourceMetadata metadata, JsonMapper json) {
        this.metadata = metadata;
        this.json = json;
    }

    void register(@Observes Filters filters) {
        filters.register(this::requireBearer, 100);
    }

    private void requireBearer(RoutingContext context) {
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
        if (!isSupportedBearerToken(token)) {
            reject(context, path);
            return;
        }
        context.next();
    }

    private static boolean isSupportedBearerToken(String token) {
        if (token.isEmpty()) {
            return false;
        }
        boolean hasKnownPrefix = token.startsWith(API_KEY_PREFIX) || token.startsWith(OAUTH_TOKEN_PREFIX);
        if (!hasKnownPrefix) {
            return false;
        }
        return token.chars().allMatch(character -> character > ' ' && character < 127);
    }

    private static boolean isMcpPath(String path) {
        return "/mcp".equals(path) || path.startsWith("/mcp/");
    }

    private void reject(RoutingContext context, String instance) {
        String challenge = "Bearer resource_metadata=\"" + metadata.metadataUrl(context) + "\"";
        String body = problemJson(instance);
        context.response()
                .setStatusCode(401)
                .putHeader("Content-Type", PROBLEM_JSON)
                .putHeader("WWW-Authenticate", challenge)
                .end(body);
    }

    String problemJson(String instance) {
        String errorId = UUID.randomUUID().toString();
        log(errorId, instance);
        return json.writeValueAsString(json.createObjectNode()
                .put("type", "about:blank")
                .put("title", "Unauthorized")
                .put("status", 401)
                .put("detail", "A valid Bearer ahm_... API key or aht_... OAuth token is required")
                .put("instance", instance)
                .put("errorId", errorId));
    }

    /**
     * The same event as in the log of the server. The fields are removed afterwards, because this can run where no
     * request context keeps them apart.
     */
    private static void log(String errorId, String path) {
        Map<String, String> fields = Map.of(
                "event", "request.problem",
                "requestId", errorId,
                "status", "401",
                "path", CONTROL_CHARACTERS.matcher(path).replaceAll("?"));
        fields.forEach(MDC::put);
        try {
            LOG.info("request problem");
        } finally {
            fields.keySet().forEach(MDC::remove);
        }
    }
}
