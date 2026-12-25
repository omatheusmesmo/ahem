package dev.omatheusmesmo.ahem.adapter.out.network.x;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "x-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/2")
public interface XOAuthApiClient {

    @POST
    @Path("/oauth2/token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    TokenResponse token(
            @HeaderParam("Authorization") String authorization,
            @FormParam("grant_type") String grantType,
            @FormParam("code") String code,
            @FormParam("code_verifier") String codeVerifier,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("refresh_token") String refreshToken);

    @POST
    @Path("/oauth2/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    void revoke(
            @HeaderParam("Authorization") String authorization,
            @FormParam("token") String token);

    @GET
    @Path("/users/me")
    @Produces(MediaType.APPLICATION_JSON)
    UserMeResponse usersMe(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("user.fields") String userFields);

    @JqMapped
    record TokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("expires_in") Long expiresIn,
            @JqName("refresh_token") String refreshToken,
            @JqName("refresh_token_expires_in") Long refreshTokenExpiresIn) {
    }

    record UserMeResponse(UserData data) {
    }

    @JqMapped
    record UserData(String id, String username, String name,
            @JqName("subscription_type") String subscriptionType) {
    }
}
