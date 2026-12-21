package dev.omatheusmesmo.ahem.mcp;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.quarkus.runtime.annotations.RegisterForReflection;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
public class McpProtectedResourceMetadata {

    public static final String WELL_KNOWN_PATH = "/.well-known/oauth-protected-resource";
    private static final List<String> BEARER_METHODS = List.of("header");
    private static final List<String> SCOPES = List.of("reader", "editor", "approver");

    private final McpConfig config;
    private final JsonMapper jsonMapper;

    public McpProtectedResourceMetadata(McpConfig config, JsonMapper jsonMapper) {
        this.config = config;
        this.jsonMapper = jsonMapper;
    }

    void register(@Observes Filters filters) {
        filters.register(this::handle, 110);
    }

    private void handle(RoutingContext context) {
        if (!WELL_KNOWN_PATH.equals(context.normalizedPath()) || !"GET".equalsIgnoreCase(context.request().method().name())) {
            context.next();
            return;
        }
        String baseUrl = resolveBaseUrl(context);
        String authServer = stripTrailingSlash(config.serverUrl());
        Metadata payload = new Metadata(baseUrl + "/mcp", List.of(authServer), BEARER_METHODS, SCOPES);
        context.response()
                .setStatusCode(200)
                .putHeader("Content-Type", "application/json")
                .putHeader("Cache-Control", "no-store")
                .end(jsonMapper.writeValueAsString(payload));
    }

    String metadataUrl(RoutingContext context) {
        return resolveBaseUrl(context) + WELL_KNOWN_PATH;
    }

    private String resolveBaseUrl(RoutingContext context) {
        if (config.publicBaseUrl().isPresent() && !config.publicBaseUrl().get().isBlank()) {
            return stripTrailingSlash(config.publicBaseUrl().get().strip());
        }
        String scheme = context.request().scheme();
        String authority = context.request().authority() == null ? "localhost" : context.request().authority().toString();
        return scheme + "://" + authority;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @RegisterForReflection
    record Metadata(
            String resource,
            @JsonProperty("authorization_servers") List<String> authorizationServers,
            @JsonProperty("bearer_methods_supported") List<String> bearerMethodsSupported,
            @JsonProperty("scopes_supported") List<String> scopesSupported) {
    }
}
