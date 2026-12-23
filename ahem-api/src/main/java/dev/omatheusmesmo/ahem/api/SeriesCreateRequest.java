package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/series}.
 */
public record SeriesCreateRequest(
        @NotBlank(message = "is required and must not be blank") @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,127}", message = "must be 1 to 128 lowercase letters, digits or hyphens, starting with a letter or digit") String slug,
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String title,
        @Size(max = 64, message = "must have at most {max} characters") String timezone) {
}
