package dev.omatheusmesmo.ahem.kit;

import java.time.LocalTime;
import java.util.List;

public record KitPublicationDescriptor(
        String kitFolder,
        int folderOrder,
        KitPublicationFormat format,
        LocalTime scheduledTime,
        Boolean aiGenerated,
        Boolean madeForKids,
        List<KitItemDescriptor> items) {

    public KitPublicationDescriptor {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
