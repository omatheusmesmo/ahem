package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.NetworkAppRequest;
import dev.omatheusmesmo.ahem.api.PastedTokenRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.AppSource;
import dev.omatheusmesmo.ahem.application.oauth.ConnectionChecks;
import dev.omatheusmesmo.ahem.application.oauth.ConnectionFailure;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppInUseException;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.NetworkNotConfiguredException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthAuthorization;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.application.oauth.PastedTokenRefusedException;
import dev.omatheusmesmo.ahem.application.oauth.PastedTokenService;
import dev.omatheusmesmo.ahem.application.web.AccountsUiService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/accounts")
public class UiAccountsResource {

    private static final Pattern ONE_VALUE = Pattern.compile(NetworkAppRequest.ONE_VALUE);
    private static final String ENTER_AGAIN = "/ui/accounts?flash=" + UiNotice.ENTER_AGAIN.code();

    private final Template accounts;
    private final Template disconnectConfirm;
    private final AccountsUiService views;
    private final OAuthService oauth;
    private final AccountService accountService;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final UiNavModel navigation;

    private final CurrentActor currentActor;
    private final NetworkAppService apps;
    private final ConnectionChecks checks;
    private final PastedTokenService pastedTokens;

    @Inject
    UiAccountsResource(
            @Location("ui/accounts.html") Template accounts,
            @Location("ui/disconnect-confirm.html") Template disconnectConfirm,
            AccountsUiService views,
            OAuthService oauth,
            AccountService accountService,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver,
            UiCsrf csrf,
            RoutingContext routingContext,
            CurrentActor currentActor,
            NetworkAppService apps,
            UiNavModel navigation,
            ConnectionChecks checks,
            PastedTokenService pastedTokens) {
        this.pastedTokens = pastedTokens;
        this.checks = checks;
        this.apps = apps;
        this.navigation = navigation;
        this.currentActor = currentActor;
        this.accounts = accounts;
        this.disconnectConfirm = disconnectConfirm;
        this.views = views;
        this.oauth = oauth;
        this.accountService = accountService;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash, @QueryParam("saved") String saved,
            @QueryParam("connected") UUID connected) {
        AccountsUiService.Page page = views.snapshot(currentActor.userId(), navigation.isInstanceAdmin());
        boolean canManage = currentActor.roles().contains(Role.APPROVER);
        TemplateInstance rendered = accounts
                .data("active", "accounts")
                .data("flash", notice(flash, connected))
                .data("page", page)
                .data("continueTo", canManage ? page.networkWithOwnApp(saved) : null)
                .data("canManage", canManage)
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("confirmUrl", UiSecurityResource.stepUpUrl("/ui/accounts"));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private String notice(String flash, UUID connected) {
        if (connected == null || !UiNotice.ACCOUNT_CONNECTED.code().equals(flash)) {
            return UiNotice.text(flash);
        }
        return accountService.findById(currentActor.userId(), connected)
                .map(UiNotice::connected)
                .orElse(null);
    }

    @RolesAllowed(Roles.APPROVER)
    @GET
    @Path("disconnect-confirm")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance disconnectConfirmPage(@QueryParam("id") UUID id) {
        TemplateInstance rendered = disconnectConfirm
                .data("active", "accounts")
                .data("id", id)
                .data("stepUpFresh", stepUp.isWebStepUpFresh());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.APPROVER)
    @GET
    @Path("connect/{network}")
    public Response connect(@PathParam("network") String rawNetwork, @QueryParam("app") String app) {
        Network network = parseNetwork(rawNetwork);
        AppSource source = parseSource(app);
        if (!stepUp.isWebStepUpFresh()) {
            String query = source == null ? "" : "?app=" + source.name().toLowerCase(Locale.ROOT);
            return UiSecurityResource.redirectToStepUp("/ui/accounts/connect/" + network.name() + query);
        }
        if (checks.blocked(network)) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.CONNECT_BLOCKED);
        }
        OAuthAuthorization authorization;
        try {
            authorization = oauth.startConnect(currentActor.userId(), network, source);
        } catch (NetworkNotConfiguredException refused) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.NO_DEVELOPER_APP);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "ACCOUNT_CONNECT_STARTED", rawNetwork, "SUCCESS",
                actor.clientAddress());
        return Response.seeOther(authorization.authorizationUrl()).build();
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response connectWithToken(@FormParam("network") String rawNetwork, @FormParam("token") String pasted,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(ENTER_AGAIN);
        }
        Network network = parseNetwork(rawNetwork);
        if (blankToNull(pasted) == null || pasted.length() > PastedTokenRequest.MAX_LENGTH
                || !ONE_VALUE.matcher(pasted).matches()) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.TOKEN_MALFORMED);
        }
        SocialAccount account;
        try {
            account = pastedTokens.connect(currentActor.userId(), network, Secret.of(pasted.strip()));
        } catch (PastedTokenRefusedException refused) {
            return UiWebFlash.redirect("/ui/accounts", refused.failure() == ConnectionFailure.PERSONAL_ACCOUNT
                    ? UiNotice.TOKEN_PERSONAL
                    : UiNotice.TOKEN_REFUSED);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.recordAccount(actor.actor(), actor.actorType(), "ACCOUNT_CONNECTED", account, "SUCCESS",
                actor.clientAddress());
        return UiWebFlash.redirect("/ui/accounts", UiNotice.TOKEN_CONNECTED);
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("disconnect")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response disconnect(@FormParam("id") UUID id, @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/accounts/disconnect-confirm?id=" + id);
        }
        Optional<SocialAccount> account = Optional.ofNullable(id)
                .flatMap(known -> accountService.findById(currentActor.userId(), known));
        if (account.isEmpty() || !accountService.delete(currentActor.userId(), id)) {
            throw new NotFoundException("There is no account " + id);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.recordAccount(actor.actor(), actor.actorType(), "ACCOUNT_DISCONNECTED", account.get(),
                "SUCCESS", actor.clientAddress());
        return UiWebFlash.redirect("/ui/accounts", UiNotice.ACCOUNT_DISCONNECTED);
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("app")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response saveApp(@FormParam("network") String rawNetwork, @FormParam("clientId") String clientId,
            @FormParam("clientSecret") String clientSecret, @FormParam("configurationId") String configurationId,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(ENTER_AGAIN);
        }
        Network network = parseNetwork(rawNetwork);
        if (blankToNull(clientId) == null || blankToNull(clientSecret) == null || clientId.length() > 512
                || clientSecret.length() > 2048) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.APP_INCOMPLETE);
        }
        String configuration = blankToNull(configurationId);
        if (configuration != null && (configuration.length() > 512 || !ONE_VALUE.matcher(configuration).matches()
                || network != Network.INSTAGRAM)) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.APP_MALFORMED);
        }
        if (!ONE_VALUE.matcher(clientId).matches() || !ONE_VALUE.matcher(clientSecret).matches()) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.APP_MALFORMED);
        }
        try {
            apps.save(currentActor.userId(), network, clientId, Secret.of(clientSecret), configuration);
        } catch (NetworkAppInUseException refused) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.APP_IN_USE_ON_SAVE);
        }
        recordApp("NETWORK_APP_SAVED", network);
        return UiWebFlash.redirect("/ui/accounts?saved=" + network.name(), UiNotice.APP_SAVED);
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("app/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response deleteApp(@FormParam("network") String rawNetwork, @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/accounts");
        }
        Network network = parseNetwork(rawNetwork);
        try {
            if (!apps.delete(currentActor.userId(), network)) {
                throw new NotFoundException("There is no developer app for " + network);
            }
        } catch (NetworkAppInUseException refused) {
            return UiWebFlash.redirect("/ui/accounts", UiNotice.APP_IN_USE_ON_DELETE);
        }
        recordApp("NETWORK_APP_DELETED", network);
        return UiWebFlash.redirect("/ui/accounts", UiNotice.APP_REMOVED);
    }

    private void recordApp(String action, Network network) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), action, NetworkClientSettings.slug(network), "SUCCESS",
                actor.clientAddress());
    }

    private static AppSource parseSource(String raw) {
        if ("own".equals(raw)) {
            return AppSource.OWN;
        }
        return "instance".equals(raw) ? AppSource.INSTANCE : null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static Network parseNetwork(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new NotFoundException("Unknown network");
        }
        try {
            return Network.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            throw new NotFoundException("Unknown network: " + raw);
        }
    }
}
