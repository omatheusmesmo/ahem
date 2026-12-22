package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.CreatedApiKey;
import dev.omatheusmesmo.ahem.application.security.LockdownActiveException;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/access")
public class UiAccessResource {

    private static final int DEFAULT_PAGE_SIZE = 50;
    private static final String ACCESS_PAGE = "/ui/access";
    private static final int MAX_NAME_LENGTH = 128;
    private static final Pattern EXPIRY_DAYS = Pattern.compile("[1-9]\\d{0,3}");

    private final Template accessTemplate;
    private final OAuthAuthorizationServerService oauthServer;
    private final ApiKeyService apiKeys;
    private final WebSecurityConfig securityConfig;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final Clock clock;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final CurrentActor currentActor;

    private final Template createdTemplate;
    private final StepUpGuard stepUp;

    @Inject
    UiAccessResource(
            @Location("ui/access.html") Template accessTemplate,
            @Location("ui/api-key-created.html") Template createdTemplate,
            StepUpGuard stepUp,
            OAuthAuthorizationServerService oauthServer,
            ApiKeyService apiKeys,
            WebSecurityConfig securityConfig,
            AuditService audit,
            AuditActorResolver actorResolver,
            Clock clock,
            UiCsrf csrf,
            RoutingContext routingContext,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.accessTemplate = accessTemplate;
        this.createdTemplate = createdTemplate;
        this.stepUp = stepUp;
        this.oauthServer = oauthServer;
        this.apiKeys = apiKeys;
        this.securityConfig = securityConfig;
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.clock = clock;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash) {
        PageRequest page = new PageRequest(0, DEFAULT_PAGE_SIZE);
        Instant now = clock.instant();
        Duration staleThreshold = Duration.ofDays(Math.max(1, securityConfig.apiKey().staleWarningDays()));
        List<GrantView> grants = oauthServer.listGrants(currentActor.userId(), page).stream().map(UiAccessResource::toGrantView)
                .toList();
        List<ApiKeyView> keys = apiKeys.list(currentActor.userId(), page).stream()
                .map(key -> toApiKeyView(key, now, staleThreshold))
                .toList();
        TemplateInstance rendered = accessTemplate
                .data("active", "access")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("grants", grants)
                .data("keys", keys)
                .data("keyRoles", grantableRoles().stream().map(Role::roleName).toList())
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("stepUpUrl", UiSecurityResource.stepUpUrl(ACCESS_PAGE));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("grants/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response revokeGrant(@FormParam("id") UUID id, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(ACCESS_PAGE);
        }
        if (id == null || !oauthServer.revokeGrant(currentActor.userId(), id, "web_ui_revoked")) {
            throw new NotFoundException("There is no such OAuth grant");
        }
        return UiWebFlash.redirect(ACCESS_PAGE, "OAuth grant revoked.");
    }

    @POST
    @Path("keys/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response revokeKey(@FormParam("id") UUID id, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(ACCESS_PAGE);
        }
        if (id == null || !apiKeys.revoke(currentActor.userId(), id)) {
            throw new NotFoundException("There is no such API key");
        }
        record("API_KEY_REVOKED", id);
        return UiWebFlash.redirect(ACCESS_PAGE, "API key revoked.");
    }

    @POST
    @Path("keys/create")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response createKey(@FormParam("name") String name, @FormParam("role") String roleName,
            @FormParam("expiresInDays") String expiresInDays, @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        Role role = grantableRoles().stream()
                .filter(candidate -> candidate.roleName().equals(roleName))
                .findFirst()
                .orElse(null);
        String days = expiresInDays == null ? "" : expiresInDays.strip();
        if (name == null || name.isBlank() || name.strip().length() > MAX_NAME_LENGTH || role == null
                || !(days.isEmpty() || EXPIRY_DAYS.matcher(days).matches())) {
            return UiWebFlash.redirect(ACCESS_PAGE, "Give the key a name, a role you hold and, if you want it to expire,"
                    + " a number of days from 1 to 9999.");
        }
        boolean sensitive = !currentActor.ownerIsInstanceAdmin() || role == Role.APPROVER || role == Role.ADMIN;
        if (sensitive && !stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(ACCESS_PAGE);
        }
        Instant expiresAt = days.isEmpty() ? null : clock.instant().plus(Duration.ofDays(Integer.parseInt(days)));
        CreatedApiKey created;
        try {
            created = apiKeys.createUnlessLockedDown(currentActor.userId(), name.strip(), EnumSet.of(role),
                    expiresAt);
        } catch (LockdownActiveException refused) {
            return UiWebFlash.redirect(ACCESS_PAGE, refused.getMessage());
        }
        record("API_KEY_CREATED", created.apiKey().id());
        TemplateInstance rendered = createdTemplate
                .data("active", "access")
                .data("flash", null)
                .data("name", created.apiKey().name())
                .data("secret", created.secret());
        return Response.ok(UiTemplateSupport.withCsrf(rendered, routingContext, csrf)).build();
    }

    private List<Role> grantableRoles() {
        List<Role> roles = new ArrayList<>(currentActor.roles());
        if (currentActor.isInstanceAdmin()) {
            roles.add(Role.ADMIN);
        }
        return roles;
    }

    private void record(String action, UUID keyId) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), action, keyId.toString(), "SUCCESS", actor.clientAddress());
    }

    private static GrantView toGrantView(OAuthGrant grant) {
        return new GrantView(
                grant.id(),
                grant.clientName(),
                grant.role().roleName(),
                grant.resource() == null ? "All API resources" : grant.resource(),
                grant.createdAt(),
                grant.lastUsedAt(),
                grant.revokedAt(),
                grant.revocationReason(),
                !grant.isRevoked());
    }

    private static ApiKeyView toApiKeyView(ApiKey key, Instant now, Duration staleThreshold) {
        String roles = key.roles().stream().sorted().map(Role::roleName).collect(Collectors.joining(", "));
        boolean expired = key.isExpired(now);
        boolean active = key.isActive(now);
        String status = key.isRevoked() ? "Revoked" : (expired ? "Expired" : "Active");
        boolean stale = key.isStale(now, staleThreshold);
        return new ApiKeyView(
                key.id(),
                key.name(),
                key.prefix(),
                roles,
                key.createdAt(),
                key.lastUsedAt(),
                key.expiresAt(),
                key.revokedAt(),
                active,
                status,
                stale);
    }

    @RegisterForReflection
    public record GrantView(
            UUID id,
            String clientName,
            String role,
            String resource,
            Instant createdAt,
            Instant lastUsedAt,
            Instant revokedAt,
            String revocationReason,
            boolean active) {
    }

    @RegisterForReflection
    public record ApiKeyView(
            UUID id,
            String name,
            String prefix,
            String roles,
            Instant createdAt,
            Instant lastUsedAt,
            Instant expiresAt,
            Instant revokedAt,
            boolean active,
            String status,
            boolean stale) {
    }
}
