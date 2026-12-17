package io.github.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * One unit of content of a publication: one post of an X thread, or the title and description of a
 * YouTube upload.
 */
public record PublicationItem(UUID id, int position, String title, String text) {

    public PublicationItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(text, "text");
        if (position < 0) {
            throw new DomainException("An item position starts at 0, got " + position);
        }
    }
}
