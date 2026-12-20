package dev.omatheusmesmo.ahem.support;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "fake-oauth", baseUri = "http://localhost:1")
public interface FakeOAuthClient {

    @POST
    @Path("/oauth/token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    FakeTokenResponse exchangeCode(
            @FormParam("grant_type") String grantType,
            @FormParam("code") String code,
            @FormParam("code_verifier") String codeVerifier,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret);

    @POST
    @Path("/oauth/token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    FakeTokenResponse refreshToken(
            @FormParam("grant_type") String grantType,
            @FormParam("refresh_token") String refreshToken,
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret);

    @GET
    @Path("/me")
    @Produces(MediaType.APPLICATION_JSON)
    FakeIdentityResponse fetchIdentity(@HeaderParam("Authorization") String authorization);

    @JqMapped
    record FakeTokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("expires_in") Long expiresIn,
            @JqName("refresh_token") String refreshToken,
            @JqName("refresh_token_expires_in") Long refreshTokenExpiresIn) {
    }

    @JqMapped
    record FakeIdentityResponse(
            @JqName("id") String id,
            @JqName("handle") String handle,
            @JqName("display_name") String displayName) {
    }
}
