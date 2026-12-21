package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitAccountRequest(@NotBlank @Size(max = 64) String network, @NotBlank @Size(max = 255) String handle) {
}
