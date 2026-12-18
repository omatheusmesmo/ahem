package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.NotBlank;

public record KitAccountRequest(@NotBlank String network, @NotBlank String handle) {
}
