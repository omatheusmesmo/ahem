package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.LongLivedTokenResponse;
import io.hyperfoil.tools.jjq.mapper.JqMapped;

/**
 * Instagram API with Unified Login: {@code graph.facebook.com} and a Business Integration System User access token,
 * which names the business portfolio and not an Instagram account.
 */
@RegisterRestClient(configKey = "instagram-unified")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface InstagramUnifiedGraphClient extends InstagramGraphApiClient {

    @GET
    @Path("/{version}/oauth/access_token")
    @Produces(MediaType.APPLICATION_JSON)
    LongLivedTokenResponse exchangeCode(
            @PathParam("version") String version,
            @QueryParam("client_id") String clientId,
            @QueryParam("client_secret") String clientSecret,
            @QueryParam("redirect_uri") String redirectUri,
            @QueryParam("code") String code);

    @GET
    @Path("/{version}/me/assigned_instagram_accounts")
    @Produces(MediaType.APPLICATION_JSON)
    AssignedAccountsResponse assignedInstagramAccounts(
            @PathParam("version") String version,
            @QueryParam("fields") String fields,
            @QueryParam("access_token") String accessToken);

    @JqMapped
    record AssignedAccountsResponse(List<AssignedAccount> data, AssignedAccountsPaging paging) {
    }

    @JqMapped
    record AssignedAccount(String id, String username) {
    }

    @JqMapped
    record AssignedAccountsPaging(String next) {
    }
}
