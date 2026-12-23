package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Body of {@code PUT /api/v1/admin/users/{id}/role-ceiling}.
 */
public record RoleCeilingRequest(
        @NotNull(message = "is required") @Pattern(regexp = "reader|editor|approver", message = "must be one of reader, editor, approver") String role) {
}
