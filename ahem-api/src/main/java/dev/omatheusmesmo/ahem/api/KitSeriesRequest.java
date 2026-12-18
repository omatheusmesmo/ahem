package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;

public record KitSeriesRequest(
        @NotBlank String slug,
        @NotBlank String title,
        String timezone,
        Boolean aiGenerated) {
}
