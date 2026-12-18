package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import tools.jackson.databind.JsonNode;

/**
 * Long-lived exchange, refresh, and identity on {@code graph.instagram.com}. Exchange and refresh
 * stay on the unversioned paths from the Instagram Login guide. Identity uses the configured
 * Graph version.
 */
@RegisterRestClient(configKey = "instagram-graph")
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LongLivedTokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("expires_in") Long expiresIn) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MeResponse(
            @JsonProperty("user_id") JsonNode userId,
            String username,
            @JsonProperty("account_type") String accountType,
            JsonNode id) {

        public String userIdText() {
            String fromUserId = text(userId);
            return fromUserId != null ? fromUserId : text(id);
        }

        private static String text(JsonNode node) {
            if (node == null || node.isNull() || node.isMissingNode()) {
                return null;
            }
            String value = node.asText();
            if (value == null || value.isBlank()) {
                return null;
            }
            return value;
        }
    }
}
