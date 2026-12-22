package dev.omatheusmesmo.ahem.kit;

import java.util.List;

/** The composition of a post with its files read and hashed. */
public record KitCompositionDescriptor(
        String title,
        String text,
        List<KitMediaRef> media,
        List<KitCompositionTarget> targets) {

    public KitCompositionDescriptor {
        media = media == null ? List.of() : List.copyOf(media);
        targets = targets == null ? List.of() : List.copyOf(targets);
    }
}
