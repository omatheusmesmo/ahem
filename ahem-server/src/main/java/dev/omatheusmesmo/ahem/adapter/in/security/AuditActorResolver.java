package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.RequestScoped;

import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.ext.web.RoutingContext;

/**
 * Resolves the actor name, actor type and client address of the current HTTP request for audit
 * logging without exposing credentials or secrets.
 */
@RequestScoped
public class AuditActorResolver {

    private final SecurityIdentity identity;
    private final RoutingContext routingContext;

    public AuditActorResolver(SecurityIdentity identity, RoutingContext routingContext) {
        this.identity = identity;
        this.routingContext = routingContext;
    }

    public ActorInfo current() {
        String address = ClientAddressResolver.resolve(routingContext.request());
        if (identity == null || identity.isAnonymous() || identity.getPrincipal() == null) {
            return new ActorInfo("anonymous", "anonymous", address);
        }
        String principal = identity.getPrincipal().getName();
        if (identity.getAttribute(WebSessionIdentityProvider.SESSION_INFO_ATTRIBUTE) != null) {
            return new ActorInfo(principal, "web", address);
        }
        if (identity.getAttribute(ApiKeyIdentityProvider.API_KEY_ID) != null) {
            return new ActorInfo(principal, "api-key", address);
        }
        return new ActorInfo(principal, "oauth", address);
    }

    public record ActorInfo(String actor, String actorType, String clientAddress) {
    }
}
