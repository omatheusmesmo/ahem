package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitPostRequest(
        @NotBlank @Size(max = 255) String kitFolder,
        int ordinal,
        @NotBlank @Size(max = 128) String slug,
        @NotBlank @Size(max = 255) String title,
        LocalDate plannedDate,
        Boolean aiGenerated,
        @Size(max = 50) List<@Valid KitPublicationRequest> publications,
        @Valid KitCompositionRequest composition) {

    public KitPostRequest {
        publications = publications == null ? List.of() : List.copyOf(publications);
    }
}
