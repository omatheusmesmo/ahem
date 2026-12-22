package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Set;

import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;

/**
 * Puts the user and the effective roles of a credential on a security identity. All three ways to authenticate go
 * through it, so none can grant more than the owner of the credential may have.
 */
final class Identities {

    static final String USER_ID = "ahem.user-id";
    static final String INSTANCE_ROLE = "ahem.instance-role";

    private Identities() {
    }

    static void apply(QuarkusSecurityIdentity.Builder identity, AppUser owner, Set<Role> carried) {
        identity.addAttribute(USER_ID, owner.id());
        identity.addAttribute(INSTANCE_ROLE, owner.account().instanceRole());
        owner.effectiveRoles(carried).stream().map(Role::roleName).forEach(identity::addRole);
        if (owner.administersInstance(carried)) {
            identity.addRole(Roles.INSTANCE_ADMIN);
        }
    }
}
