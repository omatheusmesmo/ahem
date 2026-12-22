package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * What differs from the base content for one target. An absent field keeps the base and an empty
 * {@code media} list means no media. {@code items} replaces title, text and media altogether.
 */
public record CompositionOverride(
        @Size(max = 255) String title,
        @Size(max = 50000) String text,
        @Size(max = 20) List<@NotNull UUID> media,
        @Size(min = 1, max = PublicationCreateRequest.MAX_ITEMS) List<@NotNull @Valid PublicationItemRequest> items) {
}
