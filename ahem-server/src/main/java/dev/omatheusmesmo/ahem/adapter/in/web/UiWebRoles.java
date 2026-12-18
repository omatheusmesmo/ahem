package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Set;
import java.util.stream.Collectors;

import dev.omatheusmesmo.ahem.domain.Role;

final class UiWebRoles {

    private static final Set<String> ADMIN_ROLES = Role.ADMIN.implied().stream().map(Role::roleName)
            .collect(Collectors.toUnmodifiableSet());

    private UiWebRoles() {
    }

    static Set<String> admin() {
        return ADMIN_ROLES;
    }
}
