package dev.omatheusmesmo.ahem.api;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record KitPublicationRequest(
        @NotBlank @Size(max = 255) String kitFolder,
        @NotBlank @Size(max = 32) String format,
        LocalTime scheduledTime,
        Boolean aiGenerated,
        @NotEmpty @Size(max = 50) List<@Valid KitItemRequest> items) {
}
