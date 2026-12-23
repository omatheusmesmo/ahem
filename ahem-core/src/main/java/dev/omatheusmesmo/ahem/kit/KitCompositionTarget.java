package dev.omatheusmesmo.ahem.kit;

import java.time.LocalTime;
import java.util.List;

/** One network of a composition. A {@code null} {@code media} keeps the base files. */
public record KitCompositionTarget(
        String network,
        String account,
        String format,
        LocalTime at,
        Boolean single,
        Boolean madeForKids,
        String title,
        String text,
        List<KitMediaRef> media) {

    public KitCompositionTarget {
        media = media == null ? null : List.copyOf(media);
    }
}
