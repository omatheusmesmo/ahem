package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KitPostRequest(
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String kitFolder,
        int ordinal,
        @NotBlank(message = "is required and must not be blank") @Size(max = 128, message = "must have at most {max} characters") String slug,
        @NotBlank(message = "is required and must not be blank") @Size(max = 255, message = "must have at most {max} characters") String title,
        LocalDate plannedDate,
        Boolean aiGenerated,
        @Size(max = 50, message = "must have at most {max} entries") List<@Valid KitPublicationRequest> publications,
        @Valid KitCompositionRequest composition) {

    public KitPostRequest {
        publications = publications == null ? List.of() : List.copyOf(publications);
    }
}
