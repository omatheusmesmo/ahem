package dev.omatheusmesmo.ahem.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * One unit of content of a publication: one post of an X thread, or the title and description of a
 * YouTube upload, together with its ordered media references. The alternative text describes the image
 * of a post that has exactly one image (Instagram image, LinkedIn post).
 */
public record PublicationItem(UUID id, int position, String title, String text, List<PublicationItemMedia> media,
        String altText) {

    public PublicationItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(text, "text");
        if (position < 0) {
            throw new DomainException("An item position starts at 0, got " + position);
        }
        media = media == null ? List.of() : List.copyOf(media);
        altText = altText == null || altText.isBlank() ? null : altText;
        Set<Integer> mediaPositions = new HashSet<>();
        for (PublicationItemMedia attachment : media) {
            if (!mediaPositions.add(attachment.position())) {
                throw new DomainException("Two media attachments share position " + attachment.position());
            }
        }
    }

    public PublicationItem(UUID id, int position, String title, String text, List<PublicationItemMedia> media) {
        this(id, position, title, text, media, null);
    }

    public PublicationItem(UUID id, int position, String title, String text) {
        this(id, position, title, text, List.of());
    }
}
