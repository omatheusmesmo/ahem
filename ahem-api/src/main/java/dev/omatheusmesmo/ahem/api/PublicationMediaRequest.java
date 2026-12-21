package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Media attachment input within a publication item.
 */
public record PublicationMediaRequest(
        @NotNull UUID mediaAssetId,
        @Min(0) int position,
        @NotBlank @Size(max = 32) String role) {
}
