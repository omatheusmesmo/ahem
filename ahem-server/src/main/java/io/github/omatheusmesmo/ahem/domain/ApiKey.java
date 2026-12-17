package io.github.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A credential for a machine client. Only the hash of the key is kept.
 *
 * @param keyHash SHA-256 of the key, in lowercase hexadecimal
 * @param prefix first characters of the key, shown so that a person can recognise it
 */
public record ApiKey(UUID id, String name, String keyHash, String prefix, Set<Role> roles, Instant createdAt,
        Instant lastUsedAt, Instant revokedAt) {

    public ApiKey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(keyHash, "keyHash");
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(createdAt, "createdAt");
        if (roles.isEmpty()) {
            throw new DomainException("An API key needs at least one role");
        }
        roles = Set.copyOf(roles);
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public ApiKey revoked(Instant now) {
        return isRevoked() ? this : new ApiKey(id, name, keyHash, prefix, roles, createdAt, lastUsedAt, now);
    }

    /**
     * The roles of the key together with the ones they include.
     */
    public Set<Role> grantedRoles() {
        Set<Role> granted = EnumSet.noneOf(Role.class);
        for (Role role : roles) {
            granted.addAll(role.implied());
        }
        return granted;
    }
}
