package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.ActingUser;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.arc.Arc;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * The user of the current request, for the audit log and row level security. Background threads have no request and no user.
 */
@ApplicationScoped
class SecurityIdentityActingUser implements ActingUser {

    private final SecurityIdentity identity;

    SecurityIdentityActingUser(SecurityIdentity identity) {
        this.identity = identity;
    }

    @Override
    public Optional<UUID> userId() {
        if (!Arc.container().requestContext().isActive() || identity.isAnonymous()) {
            return Optional.empty();
        }
        return Optional.ofNullable(identity.getAttribute(Identities.USER_ID));
    }

    @Override
    public boolean isInstanceAdmin() {
        return userId().isPresent() && identity.hasRole(Roles.INSTANCE_ADMIN);
    }
}
