package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A kit post written once, instead of listing every publication. */
public record KitCompositionRequest(
        @Size(max = 255) String title,
        @NotNull @Size(max = 50000) String text,
        @Size(max = 20) List<@NotNull @Valid KitMediaRequest> media,
        @NotEmpty @Size(max = 20) List<@NotNull @Valid KitCompositionTargetRequest> targets) {

    public KitCompositionRequest {
        media = media == null ? List.of() : media;
    }
}
