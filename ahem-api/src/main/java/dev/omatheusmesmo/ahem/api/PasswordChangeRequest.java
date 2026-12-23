package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/v1/me/password}. The new password follows the server's password policy.
 */
public record PasswordChangeRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 256, message = "must have at most {max} characters") String currentPassword,
        @NotBlank(message = "is required and must not be blank") @Size(max = 256, message = "must have at most {max} characters") String newPassword) {

    @Override
    public String toString() {
        return "PasswordChangeRequest[currentPassword=***, newPassword=***]";
    }
}
