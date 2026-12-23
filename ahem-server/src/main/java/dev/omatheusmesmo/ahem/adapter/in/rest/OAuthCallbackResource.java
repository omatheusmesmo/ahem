package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressPrefixResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.limits.LimitExceededException;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkiverse.bucket4j.runtime.RateLimited;
import io.vertx.ext.web.RoutingContext;

@Path("/oauth/callback")
public class OAuthCallbackResource {

    private static final String CONTINUED = "continued";

    private final OAuthService oauthService;
    private final AuditService audit;
    private final RoutingContext routingContext;

    private final CurrentActor currentActor;

    public OAuthCallbackResource(OAuthService oauthService, AuditService audit, RoutingContext routingContext,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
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
            @QueryParam("error_description") String errorDescription,
            @QueryParam(CONTINUED) String continued) {
        UUID signedInUserId = currentActor.signedInUserId().orElse(null);
        if (signedInUserId == null && continued == null && oauthService.shouldContinueOnThisSite(state, fromAnotherSite())) {
            return continueOnThisSite();
        }
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        Network network = NetworkPathParser.parse(rawNetwork);
        SocialAccount account;
        try {
            account = oauthService.completeCallback(signedInUserId, network, code, state, error, errorDescription);
        } catch (LimitExceededException refused) {
            return toAccounts(refused.getMessage());
        }
        audit.record("oauth-callback", "web", "ACCOUNT_CONNECTED", account.id().toString(), "SUCCESS", clientAddress);
        String flash = "Connected " + account.handle() + " on " + NetworkClientSettings.slug(account.network());
        return toAccounts(flash);
    }

    private static Response toAccounts(String flash) {
        return Response
                .seeOther(URI.create("/ui/accounts?flash=" + URLEncoder.encode(flash, StandardCharsets.UTF_8)))
                .build();
    }

    private boolean fromAnotherSite() {
        return "cross-site".equals(routingContext.request().getHeader("Sec-Fetch-Site"));
    }

    /**
     * The session cookie is {@code SameSite=Strict}, so the browser leaves it out when the network redirects here.
     * A navigation started by a page of this site carries it, so the page asks for the same address once more. The
     * query is encoded again before it goes into the page.
     */
    private Response continueOnThisSite() {
        StringBuilder query = new StringBuilder("?").append(CONTINUED).append("=1");
        routingContext.queryParams().forEach(parameter -> query.append('&')
                .append(URLEncoder.encode(parameter.getKey(), StandardCharsets.UTF_8))
                .append('=')
                .append(URLEncoder.encode(parameter.getValue(), StandardCharsets.UTF_8)));
        String target = query.toString().replace("&", "&amp;");
        String page = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta http-equiv="refresh" content="0;url=%s">
                <title>Connecting the account</title>
                </head>
                <body><p><a href="%s">Continue connecting the account</a></p></body>
                </html>
                """.formatted(target, target);
        return Response.ok(page).build();
    }
}
