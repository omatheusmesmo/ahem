package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/series/{slug}/posts}.
 */
public record PostCreateRequest(
        @NotNull @Min(1) Integer ordinal,
        @NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9-]{0,127}", message = "must be lowercase alphanumeric with hyphens") String slug,
        @NotBlank @Size(max = 255) String title,
        LocalDate plannedDate) {
}
