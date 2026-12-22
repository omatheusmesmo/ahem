package dev.omatheusmesmo.ahem.domain;

/**
 * Role names as constants, for {@code @RolesAllowed}. The content roles match {@link Role#roleName()}.
 */
public final class Roles {

    public static final String READER = "reader";
    public static final String EDITOR = "editor";
    public static final String APPROVER = "approver";
    /**
     * Administration of the instance (users, audit, vault, lock down, shared accounts). Held by a credential of
     * an {@code INSTANCE_ADMIN} that carries the {@code admin} key role. It grants nothing over content.
     */
    public static final String INSTANCE_ADMIN = "instance-admin";

    private Roles() {
    }
}
