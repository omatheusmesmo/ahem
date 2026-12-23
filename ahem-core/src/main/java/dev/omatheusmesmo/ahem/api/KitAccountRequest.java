package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitAccountRequest(
        @NotBlank(message = "is required: linkedin, x, twitter, instagram or youtube") @Size(max = 64, message = "must have at most {max} characters") String network,
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String handle) {
}
