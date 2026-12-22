package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Media attachment input within a publication item. The alternative text describes one image of a
 * {@code LINKEDIN_POST}.
 */
public record PublicationMediaRequest(
        @NotNull UUID mediaAssetId,
        @Min(0) int position,
        @NotBlank @Size(max = 32) String role,
        @Size(max = 1000) String altText) {

    public PublicationMediaRequest(UUID mediaAssetId, int position, String role) {
        this(mediaAssetId, position, role, null);
    }
}
