package dev.omatheusmesmo.ahem.kit;

import java.util.List;

public record KitItemDescriptor(int position, String title, String text, List<KitMediaRef> media) {

    public KitItemDescriptor {
        media = media == null ? List.of() : List.copyOf(media);
    }
}
