package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@Path("/ui/access")
public class UiAccessResource {

    private static final int DEFAULT_PAGE_SIZE = 50;

    private final Template accessTemplate;
    private final OAuthAuthorizationServerService oauthServer;
    private final ApiKeyService apiKeys;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiAccessResource(
            @Location("ui/access.html") Template accessTemplate,
            OAuthAuthorizationServerService oauthServer,
            ApiKeyService apiKeys,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.accessTemplate = accessTemplate;
        this.oauthServer = oauthServer;
        this.apiKeys = apiKeys;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash) {
        PageRequest page = new PageRequest(0, DEFAULT_PAGE_SIZE);
        List<GrantView> grants = oauthServer.listGrants(page).stream().map(UiAccessResource::toGrantView).toList();
        List<ApiKeyView> keys = apiKeys.list(page).stream().map(UiAccessResource::toApiKeyView).toList();
        TemplateInstance rendered = accessTemplate
                .data("active", "access")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("grants", grants)
                .data("keys", keys);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("grants/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response revokeGrant(@FormParam("id") UUID id, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        boolean found = id != null && oauthServer.revokeGrant(id, "web_ui_revoked");
        return UiWebFlash.redirect("/ui/access", found ? "OAuth grant revoked." : "Grant not found.");
    }

    @POST
    @Path("keys/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response revokeKey(@FormParam("id") UUID id, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        boolean found = id != null && apiKeys.revoke(id);
        return UiWebFlash.redirect("/ui/access", found ? "API key revoked." : "API key not found.");
    }

    private static GrantView toGrantView(OAuthGrant grant) {
        return new GrantView(
                grant.id(),
                grant.clientName(),
                grant.role().roleName(),
                grant.resource() == null ? "All API resources" : grant.resource(),
                grant.createdAt(),
                grant.lastUsedAt(),
                grant.revokedAt(),
                grant.revocationReason(),
                !grant.isRevoked());
    }

    private static ApiKeyView toApiKeyView(ApiKey key) {
        String roles = key.roles().stream().sorted().map(Role::roleName).collect(Collectors.joining(", "));
        return new ApiKeyView(
                key.id(),
                key.name(),
                key.prefix(),
                roles,
                key.createdAt(),
                key.lastUsedAt(),
                key.revokedAt(),
                !key.isRevoked());
    }

    @RegisterForReflection
    public record GrantView(
            UUID id,
            String clientName,
            String role,
            String resource,
            Instant createdAt,
            Instant lastUsedAt,
            Instant revokedAt,
            String revocationReason,
            boolean active) {
    }

    @RegisterForReflection
    public record ApiKeyView(
            UUID id,
            String name,
            String prefix,
            String roles,
            Instant createdAt,
            Instant lastUsedAt,
            Instant revokedAt,
            boolean active) {
    }
}
