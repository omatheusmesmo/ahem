package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.List;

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

/**
 * Short-lived code exchange on {@code api.instagram.com}. The JSON shape differs across API
 * versions: a top-level {@code access_token}, or the same fields inside {@code data}. Unknown
 * properties are ignored.
 */
@RegisterRestClient(configKey = "instagram-oauth")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/oauth")
public interface InstagramOAuthApiClient {

    @POST
    @Path("/access_token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    ShortLivedTokenResponse accessToken(
            @FormParam("client_id") String clientId,
            @FormParam("client_secret") String clientSecret,
            @FormParam("grant_type") String grantType,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("code") String code);

    @JqMapped
    record ShortLivedTokenResponse(
            @JqName("access_token") String accessToken,
            List<ShortLivedTokenEntry> data) {

        public String token() {
            if (accessToken != null && !accessToken.isBlank()) {
                return accessToken;
            }
            if (data == null) {
                return null;
            }
            for (ShortLivedTokenEntry entry : data) {
                if (entry != null && entry.accessToken() != null && !entry.accessToken().isBlank()) {
                    return entry.accessToken();
                }
            }
            return null;
        }
    }

    @JqMapped
    record ShortLivedTokenEntry(@JqName("access_token") String accessToken) {
    }
}
