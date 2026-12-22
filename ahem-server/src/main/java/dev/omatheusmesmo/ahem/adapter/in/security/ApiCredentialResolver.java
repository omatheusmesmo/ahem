package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.List;
import java.util.Map;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.ext.auth.User;
import io.vertx.ext.web.RoutingContext;

/**
 * Names the credential that the authentication step checked, for the per-credential API limit: the
 * API key id, or the OAuth grant id of a bearer token. The bucket key never contains a secret.
 */
public final class ApiCredentialResolver {

    static final String UNKNOWN = "unknown";

    private ApiCredentialResolver() {
    }

    static String resolve(RoutingContext routingContext) {
        for (SecurityIdentity identity : authenticatedIdentities(routingContext)) {
            Object apiKeyId = identity.getAttribute(ApiKeyIdentityProvider.API_KEY_ID);
            if (apiKeyId != null) {
                return "api-key:" + apiKeyId;
            }
            Object grantId = identity.getAttribute(OAuthTokenIdentityProvider.OAUTH_GRANT_ID);
            if (grantId != null) {
                return "grant:" + grantId;
            }
        }
        return UNKNOWN;
    }

    private static List<SecurityIdentity> authenticatedIdentities(RoutingContext routingContext) {
        User user = routingContext.user();
        if (user instanceof QuarkusHttpUser httpUser) {
            SecurityIdentity identity = httpUser.getSecurityIdentity();
            return identity == null || identity.isAnonymous() ? List.of() : List.of(identity);
        }
        Map<String, SecurityIdentity> identities = HttpSecurityUtils.getSecurityIdentities(routingContext);
        if (identities == null) {
            return List.of();
        }
        return identities.values().stream().filter(identity -> !identity.isAnonymous()).toList();
    }
}
