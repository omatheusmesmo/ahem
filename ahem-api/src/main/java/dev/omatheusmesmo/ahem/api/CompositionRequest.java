package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/v1/posts/{id}/composition}, and of its preview. The bounds are generous: a text
 * over the limit of a network is answered with a finding, not refused.
 */
public record CompositionRequest(
        @Size(max = 255) String title,
        @NotNull @Size(max = 50000) String body,
        Boolean aiGenerated,
        @Size(max = 20) List<@NotNull UUID> media,
        @Size(max = 20) List<@NotNull @Valid CompositionTargetRequest> targets) {

    public CompositionRequest {
        media = media == null ? List.of() : media;
        targets = targets == null ? List.of() : targets;
    }
}
