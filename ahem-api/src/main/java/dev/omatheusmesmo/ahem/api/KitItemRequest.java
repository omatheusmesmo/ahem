package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record KitItemRequest(
        int position,
        @Size(max = 255) String title,
        @NotNull @Size(max = 50000) String text,
        @Size(max = 20) List<@Valid KitMediaRequest> media,
        @Size(max = 1000) String altText) {

    public KitItemRequest {
        media = media == null ? List.of() : List.copyOf(media);
    }
}
