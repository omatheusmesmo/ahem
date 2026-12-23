package dev.omatheusmesmo.ahem.api;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** An absent {@code media} keeps the base files and an empty list means none. */
public record KitCompositionTargetRequest(
        @NotBlank @Size(max = 32) String network,
        @Size(max = 255) String account,
        @Size(max = 32) String format,
        LocalTime at,
        Boolean single,
        Boolean madeForKids,
        @Size(max = 255) String title,
        @Size(max = 50000) String text,
        @Size(max = 20) List<@NotNull @Valid KitMediaRequest> media) {
}
