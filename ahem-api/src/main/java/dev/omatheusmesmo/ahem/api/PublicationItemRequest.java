package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Item input when creating or updating a publication.
 */
public record PublicationItemRequest(
        @Min(0) int position,
        @Size(max = 255) String title,
        @NotNull @Size(max = 20000) String text,
        @Size(max = 20) List<@Valid PublicationMediaRequest> media) {

    public PublicationItemRequest {
        media = media == null ? List.of() : List.copyOf(media);
    }
}
