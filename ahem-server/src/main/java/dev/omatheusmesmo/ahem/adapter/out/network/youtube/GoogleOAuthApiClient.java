package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "google-oauth")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface GoogleOAuthApiClient {

    @POST
    @Path("/token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    TokenResponse token(
            @FormParam("grant_type") String grantType,
            @FormParam("code") String code,
            @FormParam("code_verifier") String codeVerifier,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret,
            @FormParam("refresh_token") String refreshToken);

    @POST
    @Path("/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    RestResponse<Void> revoke(@FormParam("token") String token);

    @JqMapped
    record TokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("expires_in") Long expiresIn,
            @JqName("refresh_token") String refreshToken,
            @JqName("scope") String scope,
            @JqName("token_type") String tokenType) {
    }
}
