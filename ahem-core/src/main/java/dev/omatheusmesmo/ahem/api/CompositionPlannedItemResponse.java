package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * One post as it would be sent. {@code length} is the length of the text as its network counts it.
 */
public record CompositionPlannedItemResponse(
        int position,
        String title,
        String text,
        int length,
        List<PublicationMediaResponse> media,
        String altText) {
}
