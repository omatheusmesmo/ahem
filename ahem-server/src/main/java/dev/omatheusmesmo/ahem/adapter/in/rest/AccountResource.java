package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.AccountConnectResponse;
import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthAuthorization;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@Path("/api/v1/accounts")
@Produces(MediaType.APPLICATION_JSON)
public class AccountResource {

    private final OAuthService oauthService;
    private final AccountService accountService;

    public AccountResource(OAuthService oauthService, AccountService accountService) {
        this.oauthService = oauthService;
        this.accountService = accountService;
    }

    @POST
    @Path("/connect/{network}")
    @RolesAllowed(Roles.ADMIN)
    public AccountConnectResponse connect(@PathParam("network") String rawNetwork) {
        Network network = NetworkPathParser.parse(rawNetwork);
        OAuthAuthorization authorization = oauthService.startConnect(network);
        return new AccountConnectResponse(authorization.authorizationUrl(), authorization.expiresAt());
    }

    @GET
    @RolesAllowed(Roles.READER)
    public List<AccountResponse> list(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return accountService.list(new PageRequest(page, size)).stream()
                .map(AccountResource::toResponse)
                .toList();
    }

    @GET
    @Path("/health")
    @RolesAllowed(Roles.READER)
    public List<AccountHealthResponse> health(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return accountService.health(new PageRequest(page, size)).stream()
                .map(AccountResource::toHealthResponse)
                .toList();
    }

    @GET
    @Path("/{id}")
    @RolesAllowed(Roles.READER)
    public AccountResponse get(@PathParam("id") UUID id) {
        return accountService.findById(id)
                .map(AccountResource::toResponse)
                .orElseThrow(() -> new NotFoundException("There is no account " + id));
    }

    @DELETE
    @Path("/{id}")
    @RolesAllowed(Roles.ADMIN)
    public void delete(@PathParam("id") UUID id) {
        if (!accountService.delete(id)) {
            throw new NotFoundException("There is no account " + id);
        }
    }

    private static AccountResponse toResponse(SocialAccount account) {
        return new AccountResponse(
                account.id(),
                NetworkClientSettings.slug(account.network()),
                account.externalId(),
                account.handle(),
                account.displayName(),
                account.status().name(),
                account.createdAt(),
                account.updatedAt());
    }

    private static AccountHealthResponse toHealthResponse(AccountHealth health) {
        SocialAccount account = health.account();
        return new AccountHealthResponse(
                account.id(),
                NetworkClientSettings.slug(account.network()),
                account.handle(),
                account.status().name(),
                health.healthStatus().name(),
                health.accessTokenExpiresAt(),
                health.refreshTokenExpiresAt(),
                health.reauthRequiredBy(),
                health.publishingQuotaUsed(),
                health.publishingQuotaLimit(),
                health.permissionHint());
    }
}
