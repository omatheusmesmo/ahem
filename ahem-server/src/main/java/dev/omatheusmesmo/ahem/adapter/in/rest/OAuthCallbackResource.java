package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressPrefixResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkiverse.bucket4j.runtime.RateLimited;
import io.vertx.ext.web.RoutingContext;

@Path("/oauth/callback")
public class OAuthCallbackResource {

    private final OAuthService oauthService;
    private final AuditService audit;
    private final RoutingContext routingContext;

    public OAuthCallbackResource(OAuthService oauthService, AuditService audit, RoutingContext routingContext) {
        this.oauthService = oauthService;
        this.audit = audit;
        this.routingContext = routingContext;
    }

    @GET
    @Path("/{network}")
    @Produces(MediaType.TEXT_HTML)
    @RateLimited(bucket = RateLimitBuckets.OAUTH_CALLBACK, identityResolver = ClientAddressPrefixResolver.class)
    public Response callback(
            @PathParam("network") String rawNetwork,
            @QueryParam("code") String code,
            @QueryParam("state") String state,
            @QueryParam("error") String error,
            @QueryParam("error_description") String errorDescription) {
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        Network network = NetworkPathParser.parse(rawNetwork);
        SocialAccount account = oauthService.completeCallback(network, code, state, error, errorDescription);
        audit.record("oauth-callback", "web", "ACCOUNT_CONNECTED", account.id().toString(), "SUCCESS", clientAddress);
        String flash = "Connected " + account.handle() + " on " + NetworkClientSettings.slug(account.network());
        return Response
                .seeOther(URI.create(
                        "/ui/accounts?flash=" + URLEncoder.encode(flash, StandardCharsets.UTF_8)))
                .build();
    }
}
