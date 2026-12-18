package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record KitItemRequest(
        int position,
        String title,
        @NotNull String text,
        List<@Valid KitMediaRequest> media) {

    public KitItemRequest {
        media = media == null ? List.of() : List.copyOf(media);
    }
}
