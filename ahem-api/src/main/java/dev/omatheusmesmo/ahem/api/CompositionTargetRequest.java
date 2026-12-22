package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * One account that should receive a composition. {@code single} asks X not to split the text into a
 * thread.
 */
public record CompositionTargetRequest(
        @NotNull(message = "is required") UUID accountId,
        @Size(max = 32, message = "must have at most {max} characters") String format,
        OffsetDateTime scheduledAt,
        Boolean single,
        Boolean madeForKids,
        @Valid CompositionOverride override) {
}
