package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record KitItemRequest(
        int position,
        @Size(max = 255, message = "must have at most {max} characters") String title,
        @NotNull(message = "is required") @Size(max = 50000, message = "must have at most {max} characters") String text,
        @Size(max = 20, message = "must have at most {max} entries") List<@Valid KitMediaRequest> media,
        @Size(max = 1000, message = "must have at most {max} characters") String altText) {

    public KitItemRequest {
        media = media == null ? List.of() : List.copyOf(media);
    }
}
