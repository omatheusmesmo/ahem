package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/admin/invitations}.
 *
 * @param role role ceiling of the account that accepting creates
 */
public record InvitationCreateRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotNull @Pattern(regexp = "reader|editor|approver", message = "must be one of reader, editor, approver") String role) {
}
