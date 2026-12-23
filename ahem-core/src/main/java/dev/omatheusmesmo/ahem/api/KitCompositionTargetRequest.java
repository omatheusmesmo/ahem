package dev.omatheusmesmo.ahem.api;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** An absent {@code media} keeps the base files and an empty list means none. */
public record KitCompositionTargetRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 32, message = "must have at most {max} characters") String network,
        @Size(max = 255, message = "must have at most {max} characters") String account,
        @Size(max = 32, message = "must have at most {max} characters") String format,
        LocalTime at,
        Boolean single,
        Boolean madeForKids,
        @Size(max = 255, message = "must have at most {max} characters") String title,
        @Size(max = 50000, message = "must have at most {max} characters") String text,
        @Size(max = 20, message = "must have at most {max} entries") List<@NotNull(message = "is required") @Valid KitMediaRequest> media) {
}
