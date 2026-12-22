package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

/**
 * Item representation within a {@link PublicationResponse}.
 */
public record PublicationItemResponse(
        UUID id,
        int position,
        String title,
        String text,
        List<PublicationMediaResponse> media,
        String altText) {
}
