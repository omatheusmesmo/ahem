package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.AuthenticatedGrant;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthTokenSecret;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.TokenAuthenticationRequest;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;

@ApplicationScoped
public class OAuthTokenIdentityProvider implements IdentityProvider<TokenAuthenticationRequest> {

    public static final String OAUTH_GRANT_ID = "ahem.oauth-grant-id";

    private final OAuthAuthorizationServerService oauthServer;

    public OAuthTokenIdentityProvider(OAuthAuthorizationServerService oauthServer) {
        this.oauthServer = oauthServer;
    }

    @Override
    public Class<TokenAuthenticationRequest> getRequestType() {
        return TokenAuthenticationRequest.class;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(TokenAuthenticationRequest request,
            AuthenticationRequestContext context) {
        if (!ApiKeyAuthenticationMechanism.CREDENTIAL_TYPE.equals(request.getToken().getType())) {
            return Uni.createFrom().nullItem();
        }
        String token = request.getToken().getToken();
        if (token == null || !token.startsWith(OAuthTokenSecret.ACCESS_MARKER)) {
            return Uni.createFrom().nullItem();
        }
        return context.runBlocking(() -> oauthServer.authenticateAccessToken(token)
                .map(OAuthTokenIdentityProvider::identityOf)
                .orElseThrow(() -> new AuthenticationFailedException("Invalid, expired or revoked OAuth token")));
    }

    private static SecurityIdentity identityOf(AuthenticatedGrant authenticated) {
        OAuthGrant grant = authenticated.grant();
        QuarkusSecurityIdentity.Builder identity = QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal("oauth:" + grant.clientName()))
                .addAttribute(OAUTH_GRANT_ID, grant.id());
        Identities.apply(identity, authenticated.owner(), grant.grantedRoles());
        return identity.build();
    }
}
