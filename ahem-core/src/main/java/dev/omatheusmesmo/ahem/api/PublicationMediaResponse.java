package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

/**
 * Media attachment response within a publication item.
 */
public record PublicationMediaResponse(
        UUID mediaAssetId,
        int position,
        String role,
        String altText) {
}
