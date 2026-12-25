package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/media/upload-tickets}.
 */
public record MediaUploadTicketRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String filename,
        @Positive(message = "must be more than zero") long sizeBytes,
        @NotNull(message = "is required") @Size(max = 64, message = "must have at most {max} characters") @Pattern(regexp = "[0-9a-f]{64}", message = "must be 64 lower-case hexadecimal characters") String sha256) {
}
