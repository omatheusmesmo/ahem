package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/**
 * A publication as the person approving it was shown it: its id and the version of that moment.
 */
public record ReviewedPublication(
        @NotNull(message = "is required") UUID id,
        @NotNull(message = "is required") Long version) {
}
