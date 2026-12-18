package dev.omatheusmesmo.ahem.api;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

public record KitPublicationRequest(
        @NotBlank String kitFolder,
        @NotBlank String format,
        LocalTime scheduledTime,
        Boolean aiGenerated,
        @NotEmpty List<@Valid KitItemRequest> items) {
}
