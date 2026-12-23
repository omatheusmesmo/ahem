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
        @NotNull(message = "is required") UUID mediaAssetId,
        @Min(value = 0, message = "must be {value} or more") int position,
        @NotBlank(message = "is required: PRIMARY or THUMBNAIL") @Size(max = 32, message = "must have at most {max} characters") String role,
        @Size(max = 1000, message = "must have at most {max} characters") String altText) {

    public PublicationMediaRequest(UUID mediaAssetId, int position, String role) {
        this(mediaAssetId, position, role, null);
    }
}
