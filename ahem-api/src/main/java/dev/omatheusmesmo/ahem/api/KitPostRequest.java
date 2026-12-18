package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

public record KitPostRequest(
        @NotBlank String kitFolder,
        int ordinal,
        @NotBlank String slug,
        @NotBlank String title,
        LocalDate plannedDate,
        Boolean aiGenerated,
        List<@Valid KitPublicationRequest> publications) {

    public KitPostRequest {
        publications = publications == null ? List.of() : List.copyOf(publications);
    }
}
