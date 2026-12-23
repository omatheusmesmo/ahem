package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.RequestScoped;

import dev.omatheusmesmo.ahem.domain.InstanceRole;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Who the current request acts for, whether it came with a web session, an API key or an OAuth grant.
 */
@RequestScoped
public class CurrentActor {

    private final SecurityIdentity identity;

    public CurrentActor(SecurityIdentity identity) {
        this.identity = identity;
    }

    /**
     * @throws IllegalStateException for an anonymous request
     */
    public UUID userId() {
        UUID userId = identity.getAttribute(Identities.USER_ID);
        if (userId == null) {
            throw new IllegalStateException("This request has no authenticated user");
        }
        return userId;
    }

    /** The user of the request, or empty for an anonymous one. */
    public Optional<UUID> signedInUserId() {
        return Optional.ofNullable(identity.getAttribute(Identities.USER_ID));
    }

    public InstanceRole instanceRole() {
        InstanceRole role = identity.getAttribute(Identities.INSTANCE_ROLE);
        return role == null ? InstanceRole.USER : role;
    }

    /** The effective content roles of this credential. */
    public Set<Role> roles() {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (Role role : Role.values()) {
            if (identity.hasRole(role.roleName())) {
                roles.add(role);
            }
        }
        roles.remove(Role.ADMIN);
        return roles;
    }

    /** The effective content roles by name. */
    public Set<String> roleNames() {
        return roles().stream().map(Role::roleName).collect(Collectors.toUnmodifiableSet());
    }

    /** Whether this credential may administer the instance. */
    public boolean isInstanceAdmin() {
        return identity.hasRole(Roles.INSTANCE_ADMIN);
    }

    /** Whether the owner of the credential is an instance administrator, whatever the credential carries. */
    public boolean ownerIsInstanceAdmin() {
        return instanceRole() == InstanceRole.INSTANCE_ADMIN;
    }
}
