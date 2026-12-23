package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A kit post written once, instead of listing every publication. */
public record KitCompositionRequest(
        @Size(max = 255, message = "must have at most {max} characters") String title,
        @NotNull(message = "is required") @Size(max = 50000, message = "must have at most {max} characters") String text,
        @Size(max = 20, message = "must have at most {max} entries") List<@NotNull(message = "is required") @Valid KitMediaRequest> media,
        @NotEmpty(message = "must not be empty; give at least one entry") @Size(max = 20, message = "must have at most {max} entries") List<@NotNull(message = "is required") @Valid KitCompositionTargetRequest> targets) {

    public KitCompositionRequest {
        media = media == null ? List.of() : media;
    }
}
