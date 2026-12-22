package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.AuthorizationContext;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthScopeRole;
import dev.omatheusmesmo.ahem.application.security.oauth.RedirectUriValidator;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/oauth/authorize")
public class OAuthAuthorizeResource {

    private static final String DECISION_APPROVE = "approve";
    private static final String RESPONSE_TYPE_CODE = "code";
    private static final String STEP_UP_MESSAGE = "Granting approver access needs a fresh authenticator check, because two-factor "
            + "authentication is enabled for this account. Verify with your authenticator, then choose approver again "
            + "to confirm the grant.";
    private static final String APPROVER_NOTICE = "Approver is never preselected. If you want to grant it, select approver "
            + "and authorize again. Granting it may ask for an authenticator check first.";
    private static final String NO_WEB_SESSION_MESSAGE = "Granting approver access needs a signed-in web session. "
            + "Sign in to the web UI at /ui/login, then restart the sign-in flow from your client.";

    private final Template authorizeTemplate;
    private final Template errorTemplate;
    private final OAuthAuthorizationServerService oauthServer;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final CurrentActor currentActor;

    @Inject
    OAuthAuthorizeResource(
            @Location("ui/oauth-authorize.html") Template authorizeTemplate,
            @Location("ui/oauth-error.html") Template errorTemplate,
            OAuthAuthorizationServerService oauthServer,
            StepUpGuard stepUp,
            UiCsrf csrf,
            RoutingContext routingContext,
            AuditService audit,
            AuditActorResolver actorResolver,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.authorizeTemplate = authorizeTemplate;
        this.errorTemplate = errorTemplate;
        this.oauthServer = oauthServer;
        this.stepUp = stepUp;
        this.csrf = csrf;
        this.routingContext = routingContext;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public Response consentPage(
            @QueryParam("response_type") String responseType,
            @QueryParam("client_id") String clientId,
            @QueryParam("redirect_uri") String redirectUri,
            @QueryParam("state") String state,
            @QueryParam("code_challenge") String codeChallenge,
            @QueryParam("code_challenge_method") String codeChallengeMethod,
            @QueryParam("scope") String scope,
            @QueryParam("resource") String resource) {
        try {
            AuthorizationContext context = oauthServer.validateAuthorizationRequest(
                    clientId, redirectUri, responseType, codeChallenge, codeChallengeMethod, scope, resource);
            String notice = OAuthScopeRole.requests(scope, Role.APPROVER) ? APPROVER_NOTICE : null;
            return renderConsent(context, state, null, null, notice);
        } catch (OAuthProtocolException invalid) {
            return renderError(invalid.description());
        }
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response submitConsent(
            @FormParam("csrf-token") String csrfToken,
            @FormParam("decision") String decision,
            @FormParam("client_id") String clientId,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("state") String state,
            @FormParam("code_challenge") String codeChallenge,
            @FormParam("code_challenge_method") String codeChallengeMethod,
            @FormParam("resource") String resource,
            @FormParam("role") String rawRole) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return renderError("Invalid CSRF token. Restart the sign-in flow from your client.");
        }
        AuthorizationContext validated;
        try {
            validated = oauthServer.validateAuthorizationRequest(
                    clientId, redirectUri, RESPONSE_TYPE_CODE, codeChallenge, codeChallengeMethod, null, resource);
        } catch (OAuthProtocolException invalid) {
            return renderError(invalid.description());
        }
        if (!DECISION_APPROVE.equals(decision)) {
            return Response.status(Response.Status.FOUND)
                    .location(appendQuery(validated.redirectUri(), "error", "access_denied", "state", state))
                    .build();
        }
        Optional<Role> chosen = OAuthScopeRole.parseChosenRole(rawRole);
        if (chosen.isEmpty()) {
            return renderError("Select a valid role: reader, editor or approver.");
        }
        if (!currentActor.roles().contains(chosen.get())) {
            return renderError("Your account cannot grant the " + chosen.get().roleName() + " role.");
        }
        if (chosen.get() == Role.APPROVER) {
            if (stepUp.currentSession() == null) {
                return renderError(NO_WEB_SESSION_MESSAGE);
            }
            if (!stepUp.isApproverGrantAllowed()) {
                String returnTo = authorizationReturnTo(validated, state, Role.APPROVER);
                return renderConsent(validated, state, STEP_UP_MESSAGE,
                        UiSecurityResource.oauthStepUpUrl(returnTo), null);
            }
        }
        try {
            String code = oauthServer.issueAuthorizationCode(
                    currentActor.userId(),
                    validated.client().id(),
                    validated.redirectUri(),
                    validated.codeChallenge(),
                    validated.codeChallengeMethod(),
                    validated.resource(),
                    chosen.get());
            if (chosen.get() == Role.APPROVER) {
                AuditActorResolver.ActorInfo actor = actorResolver.current();
                audit.record(actor.actor(), actor.actorType(), "OAUTH_APPROVER_GRANTED", validated.client().id(),
                        "SUCCESS", actor.clientAddress());
            }
            return Response.status(Response.Status.FOUND)
                    .location(appendQuery(validated.redirectUri(), "code", code, "state", state))
                    .build();
        } catch (OAuthProtocolException invalid) {
            return renderError(invalid.description());
        }
    }

    private Response renderConsent(AuthorizationContext context, String state, String message, String stepUpUrl,
            String notice) {
        Set<Role> mine = currentActor.roles();
        Role preselected = Stream.of(context.defaultRole(), Role.EDITOR, Role.READER)
                .filter(mine::contains)
                .findFirst()
                .orElse(Role.READER);
        List<RoleOption> roles = OAuthScopeRole.allowedRoles().stream()
                .filter(mine::contains)
                .map(role -> new RoleOption(role.roleName(), roleLabel(role), role == preselected))
                .toList();
        String redirectHost = RedirectUriValidator.hostOf(context.redirectUri());
        boolean nonLoopback = redirectHost != null && !RedirectUriValidator.isLoopbackHost(redirectHost);
        TemplateInstance page = authorizeTemplate
                .data("clientName", context.client().clientName())
                .data("clientId", context.client().id())
                .data("redirectUri", context.redirectUri())
                .data("redirectHost", redirectHost == null ? "" : redirectHost)
                .data("nonLoopback", nonLoopback)
                .data("state", state == null ? "" : state)
                .data("codeChallenge", context.codeChallenge())
                .data("codeChallengeMethod", context.codeChallengeMethod())
                .data("resource", context.resource() == null ? "" : context.resource())
                .data("roles", roles)
                .data("stepUpMessage", message)
                .data("stepUpUrl", stepUpUrl)
                .data("notice", notice)
                .data("csrfToken", csrf.token(routingContext));
        return Response.ok(page.render()).type(MediaType.TEXT_HTML).build();
    }

    private static String authorizationReturnTo(AuthorizationContext context, String state, Role role) {
        StringBuilder target = new StringBuilder("/oauth/authorize?response_type=code");
        appendParam(target, "client_id", context.client().id());
        appendParam(target, "redirect_uri", context.redirectUri());
        if (state != null && !state.isBlank()) {
            appendParam(target, "state", state);
        }
        appendParam(target, "code_challenge", context.codeChallenge());
        appendParam(target, "code_challenge_method", context.codeChallengeMethod());
        if (context.resource() != null && !context.resource().isBlank()) {
            appendParam(target, "resource", context.resource());
        }
        appendParam(target, "scope", role.roleName());
        return target.toString();
    }

    private static void appendParam(StringBuilder target, String key, String value) {
        if (target.charAt(target.length() - 1) != '?') {
            target.append('&');
        }
        target.append(encode(key)).append('=').append(encode(value));
    }

    private Response renderError(String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .type(MediaType.TEXT_HTML)
                .entity(errorTemplate.data("message", message).render())
                .build();
    }

    private static URI appendQuery(String baseUri, String firstKey, String firstValue, String stateKey,
            String stateValue) {
        StringBuilder target = new StringBuilder(baseUri);
        target.append(baseUri.contains("?") ? '&' : '?');
        target.append(encode(firstKey)).append('=').append(encode(firstValue));
        if (stateValue != null && !stateValue.isBlank()) {
            target.append('&').append(encode(stateKey)).append('=').append(encode(stateValue));
        }
        return URI.create(target.toString());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String roleLabel(Role role) {
        return switch (role) {
            case READER -> "reader (read-only access)";
            case EDITOR -> "editor (draft and schedule; cannot approve or publish)";
            case APPROVER -> "approver (includes approval and publishing when enabled)";
            case ADMIN -> "admin";
        };
    }

    @RegisterForReflection
    public record RoleOption(String value, String label, boolean selected) {
    }
}
