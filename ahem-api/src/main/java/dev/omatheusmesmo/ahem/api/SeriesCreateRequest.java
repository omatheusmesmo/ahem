package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/series}.
 */
public record SeriesCreateRequest(
        @NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,127}", message = "must be lowercase alphanumeric with hyphens") String slug,
        @NotBlank @Size(max = 255) String title,
        @Size(max = 64) String timezone) {
}
