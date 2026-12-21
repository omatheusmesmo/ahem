package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.IssuedTokens;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.ServerMetadata;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.application.security.oauth.RegistrationRateLimiter;
import dev.omatheusmesmo.ahem.domain.OAuthClient;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@Path("/")
public class OAuthServerResource {

    private static final String GRANT_AUTHORIZATION_CODE = "authorization_code";
    private static final String GRANT_REFRESH_TOKEN = "refresh_token";

    private final OAuthAuthorizationServerService service;
    private final RegistrationRateLimiter rateLimiter;
    private final JqMapper json;
    private final RoutingContext routingContext;

    public OAuthServerResource(
            OAuthAuthorizationServerService service,
            RegistrationRateLimiter rateLimiter,
            JqMapper json,
            RoutingContext routingContext) {
        this.service = service;
        this.rateLimiter = rateLimiter;
        this.json = json;
        this.routingContext = routingContext;
    }

    @GET
    @Path(".well-known/oauth-authorization-server")
    @Produces(MediaType.APPLICATION_JSON)
    public RestResponse<String> metadata() {
        ServerMetadata meta = service.metadata();
        String body;
        if (meta.registrationEndpoint() == null) {
            body = json.toJson(new AuthorizationServerMetadataWithoutRegistration(
                    meta.issuer(),
                    meta.authorizationEndpoint(),
                    meta.tokenEndpoint(),
                    meta.revocationEndpoint(),
                    meta.responseTypesSupported(),
                    meta.grantTypesSupported(),
                    meta.codeChallengeMethodsSupported(),
                    meta.tokenEndpointAuthMethodsSupported(),
                    meta.scopesSupported()));
        } else {
            body = json.toJson(new AuthorizationServerMetadata(
                    meta.issuer(),
                    meta.authorizationEndpoint(),
                    meta.tokenEndpoint(),
                    meta.registrationEndpoint(),
                    meta.revocationEndpoint(),
                    meta.responseTypesSupported(),
                    meta.grantTypesSupported(),
                    meta.codeChallengeMethodsSupported(),
                    meta.tokenEndpointAuthMethodsSupported(),
                    meta.scopesSupported()));
        }
        return RestResponse.ok(body);
    }

    @POST
    @Path("oauth/register")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public RestResponse<ClientRegistrationResponse> register(ClientRegistrationRequest request) {
        String caller = routingContext.request().remoteAddress() == null
                ? "unknown"
                : routingContext.request().remoteAddress().host();
        if (!rateLimiter.tryAcquire(caller)) {
            throw new OAuthProtocolException(429, "temporarily_unavailable",
                    "Too many client registrations; try again later");
        }
        if (request == null) {
            throw new OAuthProtocolException(400, "invalid_client_metadata", "Registration body is required");
        }
        OAuthClient client = service.registerClient(
                request.clientName(),
                request.redirectUris(),
                request.tokenEndpointAuthMethod());
        return RestResponse.ResponseBuilder.create(
                RestResponse.Status.CREATED,
                new ClientRegistrationResponse(
                        client.id(),
                        client.clientName(),
                        client.redirectUris(),
                        client.tokenEndpointAuthMethod(),
                        client.createdAt().getEpochSecond()))
                .header("Cache-Control", "no-store")
                .build();
    }

    @POST
    @Path("oauth/token")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    public RestResponse<TokenResponse> token(
            @FormParam("grant_type") String grantType,
            @FormParam("code") String code,
            @FormParam("redirect_uri") String redirectUri,
            @FormParam("client_id") String clientId,
            @FormParam("code_verifier") String codeVerifier,
            @FormParam("refresh_token") String refreshToken) {
        IssuedTokens issued;
        if (GRANT_AUTHORIZATION_CODE.equals(grantType)) {
            issued = service.exchangeAuthorizationCode(code, redirectUri, clientId, codeVerifier);
        } else if (GRANT_REFRESH_TOKEN.equals(grantType)) {
            issued = service.refreshTokens(refreshToken, clientId);
        } else {
            throw new OAuthProtocolException(400, "unsupported_grant_type",
                    "Supported grant types are authorization_code and refresh_token");
        }
        return RestResponse.ResponseBuilder.ok(new TokenResponse(
                issued.accessToken(),
                issued.refreshToken(),
                issued.tokenType(),
                issued.expiresIn(),
                issued.scope()))
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }

    @POST
    @Path("oauth/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public RestResponse<Void> revoke(
            @FormParam("token") String token,
            @FormParam("token_type_hint") String tokenTypeHint,
            @FormParam("client_id") String clientId) {
        service.revokeToken(token, clientId);
        return RestResponse.ResponseBuilder.<Void> ok()
                .header("Cache-Control", "no-store")
                .build();
    }

    @JqMapped
    @RegisterForReflection
    public record AuthorizationServerMetadata(
            String issuer,
            @JqName("authorization_endpoint") String authorizationEndpoint,
            @JqName("token_endpoint") String tokenEndpoint,
            @JqName("registration_endpoint") String registrationEndpoint,
            @JqName("revocation_endpoint") String revocationEndpoint,
            @JqName("response_types_supported") List<String> responseTypesSupported,
            @JqName("grant_types_supported") List<String> grantTypesSupported,
            @JqName("code_challenge_methods_supported") List<String> codeChallengeMethodsSupported,
            @JqName("token_endpoint_auth_methods_supported") List<String> tokenEndpointAuthMethodsSupported,
            @JqName("scopes_supported") List<String> scopesSupported) {
    }

    @JqMapped
    @RegisterForReflection
    public record AuthorizationServerMetadataWithoutRegistration(
            String issuer,
            @JqName("authorization_endpoint") String authorizationEndpoint,
            @JqName("token_endpoint") String tokenEndpoint,
            @JqName("revocation_endpoint") String revocationEndpoint,
            @JqName("response_types_supported") List<String> responseTypesSupported,
            @JqName("grant_types_supported") List<String> grantTypesSupported,
            @JqName("code_challenge_methods_supported") List<String> codeChallengeMethodsSupported,
            @JqName("token_endpoint_auth_methods_supported") List<String> tokenEndpointAuthMethodsSupported,
            @JqName("scopes_supported") List<String> scopesSupported) {
    }

    @JqMapped
    @RegisterForReflection
    public record ClientRegistrationRequest(
            @JqName("client_name") String clientName,
            @JqName("redirect_uris") List<String> redirectUris,
            @JqName("token_endpoint_auth_method") String tokenEndpointAuthMethod) {
    }

    @JqMapped
    @RegisterForReflection
    public record ClientRegistrationResponse(
            @JqName("client_id") String clientId,
            @JqName("client_name") String clientName,
            @JqName("redirect_uris") List<String> redirectUris,
            @JqName("token_endpoint_auth_method") String tokenEndpointAuthMethod,
            @JqName("client_id_issued_at") long clientIdIssuedAt) {
    }

    @JqMapped
    @RegisterForReflection
    public record TokenResponse(
            @JqName("access_token") String accessToken,
            @JqName("refresh_token") String refreshToken,
            @JqName("token_type") String tokenType,
            @JqName("expires_in") long expiresIn,
            String scope) {
    }
}
