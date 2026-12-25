package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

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

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.AuthorizationContext;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.application.security.oauth.RedirectUriValidator;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/oauth/authorize")
public class OAuthAuthorizeResource {

    private static final String DECISION_APPROVE = "approve";
    private static final String RESPONSE_TYPE_CODE = "code";
    private final Template authorizeTemplate;
    private final Template errorTemplate;
    private final OAuthAuthorizationServerService oauthServer;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final RoleConsent consent;
    private final CurrentActor currentActor;

    @Inject
    OAuthAuthorizeResource(
            @Location("ui/oauth-authorize.html") Template authorizeTemplate,
            @Location("ui/oauth-error.html") Template errorTemplate,
            OAuthAuthorizationServerService oauthServer,
            UiCsrf csrf,
            RoutingContext routingContext,
            RoleConsent consent,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.authorizeTemplate = authorizeTemplate;
        this.errorTemplate = errorTemplate;
        this.oauthServer = oauthServer;
        this.csrf = csrf;
        this.routingContext = routingContext;
        this.consent = consent;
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
            return renderConsent(context, state, null, null, consent.noticeFor(scope));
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
        RoleConsent.Choice choice = consent.choose(rawRole);
        if (choice.refusal() != null) {
            return renderError(choice.refusal());
        }
        if (choice.needsStepUp()) {
            String returnTo = authorizationReturnTo(validated, state, choice.role());
            return renderConsent(validated, state, UiSecurityResource.oauthStepUpUrl(returnTo), returnTo, null);
        }
        try {
            String code = oauthServer.issueAuthorizationCode(
                    currentActor.userId(),
                    validated.client().id(),
                    validated.redirectUri(),
                    validated.codeChallenge(),
                    validated.codeChallengeMethod(),
                    validated.resource(),
                    choice.role());
            consent.recordApproverGrant(choice.role(), validated.client().id());
            return Response.status(Response.Status.FOUND)
                    .location(appendQuery(validated.redirectUri(), "code", code, "state", state))
                    .build();
        } catch (OAuthProtocolException invalid) {
            return renderError(invalid.description());
        }
    }

    private Response renderConsent(AuthorizationContext context, String state, String stepUpUrl, String chooseRoleUrl,
            String notice) {
        List<RoleOption> roles = consent.options(context.defaultRole());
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
                .data("stepUpUrl", stepUpUrl)
                .data("chooseRoleUrl", chooseRoleUrl)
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
}
