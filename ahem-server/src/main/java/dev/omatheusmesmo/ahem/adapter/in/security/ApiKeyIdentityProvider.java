package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.AuthenticatedKey;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthTokenSecret;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.TokenAuthenticationRequest;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;

@ApplicationScoped
public class ApiKeyIdentityProvider implements IdentityProvider<TokenAuthenticationRequest> {

    /**
     * Identity attribute that holds the id of the API key.
     */
    public static final String API_KEY_ID = "ahem.api-key-id";

    private final ApiKeyService apiKeys;

    public ApiKeyIdentityProvider(ApiKeyService apiKeys) {
        this.apiKeys = apiKeys;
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
        if (token != null && token.startsWith(OAuthTokenSecret.ACCESS_MARKER)) {
            return Uni.createFrom().nullItem();
        }
        return context.runBlocking(() -> apiKeys.authenticate(token)
                .map(ApiKeyIdentityProvider::identityOf)
                .orElseThrow(() -> new AuthenticationFailedException("Unknown or revoked API key")));
    }

    private static SecurityIdentity identityOf(AuthenticatedKey authenticated) {
        ApiKey apiKey = authenticated.key();
        QuarkusSecurityIdentity.Builder identity = QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal("api-key:" + apiKey.name()))
                .addAttribute(API_KEY_ID, apiKey.id());
        Identities.apply(identity, authenticated.owner(), apiKey.grantedRoles());
        return identity.build();
    }
}
