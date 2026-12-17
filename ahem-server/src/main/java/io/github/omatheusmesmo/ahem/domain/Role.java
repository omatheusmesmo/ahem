package io.github.omatheusmesmo.ahem.domain;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * What a caller may do. Each role includes the ones before it: an editor can read, an approver can
 * edit, and an admin can do everything.
 */
public enum Role {
    READER,
    EDITOR,
    APPROVER,
    ADMIN;

    public String roleName() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Set<Role> implied() {
        return EnumSet.range(READER, this);
    }

    public static Role fromRoleName(String roleName) {
        for (Role role : values()) {
            if (role.roleName().equals(roleName)) {
                return role;
            }
        }
        throw new DomainException("Unknown role: " + roleName);
    }
}
