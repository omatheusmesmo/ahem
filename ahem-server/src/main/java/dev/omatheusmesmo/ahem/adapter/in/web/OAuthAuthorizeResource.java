package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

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

import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.AuthorizationContext;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthScopeRole;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@Path("/oauth/authorize")
public class OAuthAuthorizeResource {

    private static final String DECISION_APPROVE = "approve";
    private static final String RESPONSE_TYPE_CODE = "code";

    private final Template authorizeTemplate;
    private final Template errorTemplate;
    private final OAuthAuthorizationServerService oauthServer;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    OAuthAuthorizeResource(
            @Location("ui/oauth-authorize.html") Template authorizeTemplate,
            @Location("ui/oauth-error.html") Template errorTemplate,
            OAuthAuthorizationServerService oauthServer,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.authorizeTemplate = authorizeTemplate;
        this.errorTemplate = errorTemplate;
        this.oauthServer = oauthServer;
        this.csrf = csrf;
        this.routingContext = routingContext;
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
            List<RoleOption> roles = OAuthScopeRole.allowedRoles().stream()
                    .map(role -> new RoleOption(role.roleName(), roleLabel(role), role == context.defaultRole()))
                    .toList();
            TemplateInstance page = authorizeTemplate
                    .data("clientName", context.client().clientName())
                    .data("clientId", context.client().id())
                    .data("redirectUri", context.redirectUri())
                    .data("state", state == null ? "" : state)
                    .data("codeChallenge", context.codeChallenge())
                    .data("codeChallengeMethod", context.codeChallengeMethod())
                    .data("resource", context.resource() == null ? "" : context.resource())
                    .data("roles", roles)
                    .data("csrfToken", csrf.token(routingContext));
            return Response.ok(page.render()).type(MediaType.TEXT_HTML).build();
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
        try {
            String code = oauthServer.issueAuthorizationCode(
                    validated.client().id(),
                    validated.redirectUri(),
                    validated.codeChallenge(),
                    validated.codeChallengeMethod(),
                    validated.resource(),
                    chosen.get());
            return Response.status(Response.Status.FOUND)
                    .location(appendQuery(validated.redirectUri(), "code", code, "state", state))
                    .build();
        } catch (OAuthProtocolException invalid) {
            return renderError(invalid.description());
        }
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
