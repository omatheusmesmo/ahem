package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Who a user is in this instance: the names shown to people, the instance role, the ceiling over their own
 * resources and whether they are disabled.
 *
 * @param roleCeiling the strongest content role any credential of the user can have, never {@link Role#ADMIN}
 */
public record UserAccount(
        String displayName,
        String email,
        InstanceRole instanceRole,
        Role roleCeiling,
        UserStatus status,
        Instant disabledAt) {

    public UserAccount {
        Objects.requireNonNull(instanceRole, "instanceRole");
        Objects.requireNonNull(roleCeiling, "roleCeiling");
        Objects.requireNonNull(status, "status");
        if (roleCeiling == Role.ADMIN) {
            throw new DomainException("A role ceiling is reader, editor or approver");
        }
    }

    public static UserAccount bootstrapAdministrator(String email) {
        return new UserAccount(null, email, InstanceRole.INSTANCE_ADMIN, Role.APPROVER, UserStatus.ACTIVE, null);
    }

    public static UserAccount invited(String displayName, String email, Role roleCeiling) {
        return new UserAccount(displayName, email, InstanceRole.USER, roleCeiling, UserStatus.ACTIVE, null);
    }

    public UserAccount withRoleCeiling(Role ceiling) {
        return new UserAccount(displayName, email, instanceRole, ceiling, status, disabledAt);
    }

    public UserAccount withEmail(String address) {
        return new UserAccount(displayName, address, instanceRole, roleCeiling, status, disabledAt);
    }

    public UserAccount disabled(Instant now) {
        return new UserAccount(displayName, email, instanceRole, roleCeiling, UserStatus.DISABLED, now);
    }

    /** {@code disabledAt} becomes the moment the deletion was asked for, also for a user disabled before. */
    public UserAccount deleting(Instant now) {
        return new UserAccount(displayName, email, instanceRole, roleCeiling, UserStatus.DELETING, now);
    }

    public UserAccount enabled() {
        return new UserAccount(displayName, email, instanceRole, roleCeiling, UserStatus.ACTIVE, null);
    }
}
