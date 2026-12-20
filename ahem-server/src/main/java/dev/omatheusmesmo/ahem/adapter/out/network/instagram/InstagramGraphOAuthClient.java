package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.hyperfoil.tools.jjq.value.JqValue;

/**
 * Long-lived exchange, refresh, and identity on {@code graph.instagram.com}. Exchange and refresh
 * stay on the unversioned paths from the Instagram Login guide. Identity uses the configured
 * Graph version.
 */
@RegisterRestClient(configKey = "instagram-graph")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface InstagramGraphOAuthClient {

    @GET
    @Path("/access_token")
    @Produces(MediaType.APPLICATION_JSON)
    LongLivedTokenResponse exchangeLongLived(
            @QueryParam("grant_type") String grantType,
            @QueryParam("client_secret") String clientSecret,
            @QueryParam("access_token") String accessToken);

    @GET
    @Path("/refresh_access_token")
    @Produces(MediaType.APPLICATION_JSON)
    LongLivedTokenResponse refreshAccessToken(
            @QueryParam("grant_type") String grantType,
            @QueryParam("access_token") String accessToken);

    @GET
    @Path("/{version}/me")
    @Produces(MediaType.APPLICATION_JSON)
    MeResponse me(
            @PathParam("version") String version,
            @QueryParam("fields") String fields,
            @QueryParam("access_token") String accessToken);

    @JqMapped
    record LongLivedTokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("token_type") String tokenType,
            @JqName("expires_in") Long expiresIn) {
    }

    @JqMapped
    record MeResponse(
            @JqName("user_id") JqValue userId,
            String username,
            @JqName("account_type") String accountType,
            JqValue id) {

        public String userIdText() {
            String fromUserId = text(userId);
            return fromUserId != null ? fromUserId : text(id);
        }

        private static String text(JqValue value) {
            if (value == null || value.isNull()) {
                return null;
            }
            String text = value.asText();
            if (text == null || text.isBlank()) {
                return null;
            }
            return text;
        }
    }
}
