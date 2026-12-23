package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitSeriesRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 128, message = "must have at most {max} characters") String slug,
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String title,
        @Size(max = 64, message = "must have at most {max} characters") String timezone,
        Boolean aiGenerated) {
}
