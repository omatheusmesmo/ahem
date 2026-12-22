package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Locale;
import java.util.UUID;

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
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.OAuthAuthorization;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.application.web.AccountsUiService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/accounts")
public class UiAccountsResource {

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
            UiNavModel navigation,
            CurrentActor currentActor) {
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
    public TemplateInstance page(@QueryParam("flash") String flash) {
        TemplateInstance rendered = accounts
                .data("active", "accounts")
                .data("flash", blankToNull(flash))
                .data("page", views.snapshot(currentActor.userId(), navigation.isInstanceAdmin()));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.INSTANCE_ADMIN)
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

    @RolesAllowed(Roles.INSTANCE_ADMIN)
    @GET
    @Path("connect/{network}")
    public Response connect(@PathParam("network") String rawNetwork) {
        Network network = parseNetwork(rawNetwork);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/accounts/connect/" + network.name());
        }
        OAuthAuthorization authorization = oauth.startConnect(currentActor.userId(), network);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "ACCOUNT_CONNECT_STARTED", rawNetwork, "SUCCESS",
                actor.clientAddress());
        return Response.seeOther(authorization.authorizationUrl()).build();
    }

    @RolesAllowed(Roles.INSTANCE_ADMIN)
    @POST
    @Path("disconnect")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response disconnect(@FormParam("id") UUID id, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/accounts/disconnect-confirm?id=" + id);
        }
        if (id == null || !accountService.delete(currentActor.userId(), id)) {
            throw new NotFoundException("There is no account " + id);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "ACCOUNT_DISCONNECTED", id.toString(),
                "SUCCESS", actor.clientAddress());
        return UiWebFlash.redirect("/ui/accounts", "Account disconnected.");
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
