package io.github.omatheusmesmo.ahem.domain;

/**
 * Role names as constants, for {@code @RolesAllowed}. They match {@link Role#roleName()}.
 */
public final class Roles {

    public static final String READER = "reader";
    public static final String EDITOR = "editor";
    public static final String APPROVER = "approver";
    public static final String ADMIN = "admin";

    private Roles() {
    }
}
