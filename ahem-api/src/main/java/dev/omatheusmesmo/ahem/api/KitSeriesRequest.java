package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitSeriesRequest(
        @NotBlank @Size(max = 128) String slug,
        @NotBlank @Size(max = 255) String title,
        @Size(max = 64) String timezone,
        Boolean aiGenerated) {
}
