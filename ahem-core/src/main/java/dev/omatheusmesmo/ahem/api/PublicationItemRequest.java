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
        @Min(value = 0, message = "must be {value} or more") int position,
        @Size(max = 255, message = "must have at most {max} characters") String title,
        @NotNull(message = "is required") @Size(max = 50000, message = "must have at most {max} characters") String text,
        @Size(max = 20, message = "must have at most {max} entries") List<@Valid PublicationMediaRequest> media,
        @Size(max = 1000, message = "must have at most {max} characters") String altText) {

    public PublicationItemRequest {
        media = media == null ? List.of() : List.copyOf(media);
    }

    public PublicationItemRequest(int position, String title, String text, List<PublicationMediaRequest> media) {
        this(position, title, text, media, null);
    }
}
