package dev.omatheusmesmo.ahem.application.tenancy;

import java.util.UUID;

/**
 * Whose rows the database shows to the current work, when it is not simply the signed in user.
 *
 * @param owner the user the work runs as, or null
 * @param acrossOwners whether the rows of every user are visible
 */
public record Tenant(UUID owner, boolean acrossOwners) {

    static Tenant of(UUID owner) {
        return new Tenant(owner, false);
    }

    static Tenant everyOwner() {
        return new Tenant(null, true);
    }
}
