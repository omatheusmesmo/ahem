package dev.omatheusmesmo.ahem.application.security.oauth;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import dev.omatheusmesmo.ahem.domain.Role;

/**
 * Maps OAuth scopes to interactive roles. Administrator access is never granted via OAuth consent.
 */
public final class OAuthScopeRole {

    private static final List<Role> ALLOWED = List.of(Role.READER, Role.EDITOR, Role.APPROVER);

    private OAuthScopeRole() {
    }

    public static List<Role> allowedRoles() {
        return ALLOWED;
    }

    public static List<String> allowedScopeNames() {
        return ALLOWED.stream().map(Role::roleName).toList();
    }

    public static Role defaultRequestedRole(String scope) {
        if (scope == null || scope.isBlank()) {
            return Role.READER;
        }
        Set<Role> requested = EnumSet.noneOf(Role.class);
        for (String token : scope.trim().split("\\s+")) {
            parseRoleToken(token).ifPresent(requested::add);
        }
        Role lowest = requested.stream().min(Comparator.naturalOrder()).orElse(Role.READER);
        return lowest == Role.APPROVER ? Role.EDITOR : lowest;
    }

    public static boolean requests(String scope, Role role) {
        if (scope == null || scope.isBlank()) {
            return false;
        }
        for (String token : scope.trim().split("\\s+")) {
            if (parseRoleToken(token).filter(role::equals).isPresent()) {
                return true;
            }
        }
        return false;
    }

    public static Optional<Role> parseChosenRole(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return parseRoleToken(raw.trim());
    }

    private static Optional<Role> parseRoleToken(String token) {
        String normalized = token.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("ahem:")) {
            normalized = normalized.substring("ahem:".length());
        }
        return switch (normalized) {
            case "reader" -> Optional.of(Role.READER);
            case "editor" -> Optional.of(Role.EDITOR);
            case "approver" -> Optional.of(Role.APPROVER);
            default -> Optional.empty();
        };
    }
}
