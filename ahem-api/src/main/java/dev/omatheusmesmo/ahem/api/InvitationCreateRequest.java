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
        @NotBlank(message = "is required and must not be blank") @Email(message = "must be an email address, for example name@example.com") @Size(max = 320, message = "must have at most {max} characters") String email,
        @NotNull(message = "is required") @Pattern(regexp = "reader|editor|approver", message = "must be one of reader, editor, approver") String role) {
}
