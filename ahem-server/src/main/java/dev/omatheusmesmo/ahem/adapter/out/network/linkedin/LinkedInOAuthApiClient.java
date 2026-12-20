package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "linkedin-oauth")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/oauth/v2")
public interface LinkedInOAuthApiClient {

    @POST
    @Path("/accessToken")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    TokenResponse accessToken(
            @FormParam("grant_type") String grantType,
            @FormParam("code") String code,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret,
            @FormParam("refresh_token") String refreshToken);

    @JqMapped
    record TokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("expires_in") Long expiresIn,
            @JqName("refresh_token") String refreshToken,
            @JqName("refresh_token_expires_in") Long refreshTokenExpiresIn,
            @JqName("scope") String scope) {
    }
}
