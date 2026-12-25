package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.AccountConnectResponse;
import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.api.PastedTokenRequest;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.AppSource;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthAuthorization;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.application.oauth.PastedTokenService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@Path("/api/v1/accounts")
@Produces(MediaType.APPLICATION_JSON)
public class AccountResource {

    private final OAuthService oauthService;
    private final AccountService accountService;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    private final CurrentActor currentActor;
    private final PastedTokenService pastedTokens;

    public AccountResource(
            OAuthService oauthService,
            AccountService accountService,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver,
            CurrentActor currentActor,
            PastedTokenService pastedTokens) {
        this.pastedTokens = pastedTokens;
        this.currentActor = currentActor;
        this.oauthService = oauthService;
        this.accountService = accountService;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    @POST
    @Path("/connect/{network}")
    @RolesAllowed(Roles.APPROVER)
    public AccountConnectResponse connect(@PathParam("network") String rawNetwork,
            @QueryParam("app") @Pattern(regexp = "own|instance") String app) {
        Network network = NetworkPathParser.parse(rawNetwork);
        OAuthAuthorization authorization = oauthService.startConnect(currentActor.userId(), network,
                app == null ? null : AppSource.valueOf(app.toUpperCase(Locale.ROOT)));
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "ACCOUNT_CONNECT_STARTED",
                NetworkClientSettings.slug(network), "SUCCESS", actor.clientAddress());
        return new AccountConnectResponse(authorization.authorizationUrl(), authorization.expiresAt());
    }

    @POST
    @Path("/connect/{network}/token")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.APPROVER)
    public AccountResponse connectWithToken(@PathParam("network") String rawNetwork,
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode, @Valid @NotNull PastedTokenRequest request) {
        stepUp.requireRestStepUp(totpCode);
        SocialAccount account = pastedTokens.connect(currentActor.userId(), NetworkPathParser.parse(rawNetwork),
                Secret.of(request.token().strip()));
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.recordAccount(actor.actor(), actor.actorType(), "ACCOUNT_CONNECTED", account, "SUCCESS",
                actor.clientAddress());
        return toResponse(account);
    }

    @GET
    @RolesAllowed(Roles.READER)
    public List<AccountResponse> list(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return accountService.list(currentActor.userId(), new PageRequest(page, size)).stream()
                .map(AccountResource::toResponse)
                .toList();
    }

    @GET
    @Path("/health")
    @RolesAllowed(Roles.READER)
    public List<AccountHealthResponse> health(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return accountService.health(currentActor.userId(), new PageRequest(page, size)).stream()
                .map(AccountResource::toHealthResponse)
                .toList();
    }

    @GET
    @Path("/{id}")
    @RolesAllowed(Roles.READER)
    public AccountResponse get(@PathParam("id") UUID id) {
        return accountService.findById(currentActor.userId(), id)
                .map(AccountResource::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("There is no account " + id));
    }

    @DELETE
    @Path("/{id}")
    @RolesAllowed(Roles.APPROVER)
    public void delete(
            @PathParam("id") UUID id,
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode) {
        stepUp.requireRestStepUp(totpCode);
        SocialAccount account = accountService.findById(currentActor.userId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no account " + id));
        if (!accountService.delete(currentActor.userId(), id)) {
            throw new ResourceNotFoundException("There is no account " + id);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.recordAccount(actor.actor(), actor.actorType(), "ACCOUNT_DISCONNECTED", account, "SUCCESS",
                actor.clientAddress());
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
                account.updatedAt(),
                account.longPosts());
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
