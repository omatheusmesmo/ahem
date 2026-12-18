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

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@Path("/oauth/callback")
public class OAuthCallbackResource {

    private final OAuthService oauthService;

    public OAuthCallbackResource(OAuthService oauthService) {
        this.oauthService = oauthService;
    }

    @GET
    @Path("/{network}")
    @Produces(MediaType.TEXT_HTML)
    public Response callback(
            @PathParam("network") String rawNetwork,
            @QueryParam("code") String code,
            @QueryParam("state") String state,
            @QueryParam("error") String error,
            @QueryParam("error_description") String errorDescription) {
        Network network = NetworkPathParser.parse(rawNetwork);
        SocialAccount account = oauthService.completeCallback(network, code, state, error, errorDescription);
        String flash = "Connected " + account.handle() + " on " + NetworkClientSettings.slug(account.network());
        return Response
                .seeOther(URI.create(
                        "/ui/accounts?flash=" + URLEncoder.encode(flash, StandardCharsets.UTF_8)))
                .build();
    }
}
