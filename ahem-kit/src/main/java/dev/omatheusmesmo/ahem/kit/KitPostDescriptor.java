package dev.omatheusmesmo.ahem.kit;

import java.time.LocalDate;
import java.util.List;

public record KitPostDescriptor(
        String kitFolder,
        int ordinal,
        String slug,
        String title,
        LocalDate plannedDate,
        Boolean aiGenerated,
        List<KitPublicationDescriptor> publications,
        KitCompositionDescriptor composition) {

    public KitPostDescriptor {
        publications = publications == null ? List.of() : List.copyOf(publications);
    }
}
