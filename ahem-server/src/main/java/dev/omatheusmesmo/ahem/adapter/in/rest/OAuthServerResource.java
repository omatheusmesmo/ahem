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

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressPrefixResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.application.security.oauth.DeviceAuthorizationService;
import dev.omatheusmesmo.ahem.application.security.oauth.DeviceAuthorizationService.IssuedDeviceCode;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.IssuedTokens;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.ServerMetadata;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.domain.OAuthClient;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkiverse.bucket4j.runtime.RateLimited;
import io.quarkus.runtime.annotations.RegisterForReflection;

@Path("/")
public class OAuthServerResource {

    private static final String GRANT_AUTHORIZATION_CODE = "authorization_code";
    private static final String GRANT_REFRESH_TOKEN = "refresh_token";

    private final OAuthAuthorizationServerService service;
    private final DeviceAuthorizationService devices;
    private final JqMapper json;

    public OAuthServerResource(OAuthAuthorizationServerService service, DeviceAuthorizationService devices,
            JqMapper json) {
        this.service = service;
        this.devices = devices;
        this.json = json;
    }

    @GET
    @Path(".well-known/oauth-authorization-server")
    @Produces(MediaType.APPLICATION_JSON)
    @RateLimited(bucket = RateLimitBuckets.OAUTH_METADATA, identityResolver = ClientAddressPrefixResolver.class)
    public RestResponse<String> metadata() {
        ServerMetadata meta = service.metadata();
        String body;
        if (meta.registrationEndpoint() == null) {
            body = json.toJson(new AuthorizationServerMetadataWithoutRegistration(
                    meta.issuer(),
                    meta.authorizationEndpoint(),
                    meta.tokenEndpoint(),
                    meta.revocationEndpoint(),
                    meta.deviceAuthorizationEndpoint(),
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
                    meta.deviceAuthorizationEndpoint(),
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
            @FormParam("refresh_token") String refreshToken,
            @FormParam("device_code") String deviceCode) {
        IssuedTokens issued;
        if (GRANT_AUTHORIZATION_CODE.equals(grantType)) {
            issued = service.exchangeAuthorizationCode(code, redirectUri, clientId, codeVerifier);
        } else if (GRANT_REFRESH_TOKEN.equals(grantType)) {
            issued = service.refreshTokens(refreshToken, clientId);
        } else if (OAuthAuthorizationServerService.GRANT_TYPE_DEVICE_CODE.equals(grantType)) {
            issued = devices.redeem(deviceCode, clientId);
        } else {
            throw new OAuthProtocolException(400, "unsupported_grant_type",
                    "Supported grant types are authorization_code, refresh_token and device_code");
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
    @Path("oauth/device_authorization")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    public RestResponse<DeviceAuthorizationResponse> deviceAuthorization(
            @FormParam("client_id") String clientId,
            @FormParam("scope") String scope,
            @FormParam("resource") String resource) {
        IssuedDeviceCode issued = devices.request(clientId, scope, resource);
        return RestResponse.ResponseBuilder.ok(new DeviceAuthorizationResponse(
                issued.deviceCode(),
                issued.userCode(),
                issued.verificationUri(),
                issued.expiresIn(),
                issued.interval()))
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
            @JqName("device_authorization_endpoint") String deviceAuthorizationEndpoint,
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
            @JqName("device_authorization_endpoint") String deviceAuthorizationEndpoint,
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
    public record DeviceAuthorizationResponse(
            @JqName("device_code") String deviceCode,
            @JqName("user_code") String userCode,
            @JqName("verification_uri") String verificationUri,
            @JqName("expires_in") long expiresIn,
            long interval) {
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
