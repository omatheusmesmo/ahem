package dev.omatheusmesmo.ahem.api;

import java.time.Instant;

/**
 * Answer of {@code POST /api/v1/media/upload-tickets}. With {@code alreadyStored} there is nothing to send and only
 * {@code asset} is set. Otherwise the file is sent with {@code method} to {@code uploadUrl} before
 * {@code expiresAt}.
 */
public record MediaUploadTicketResponse(
        boolean alreadyStored,
        MediaAssetResponse asset,
        String uploadUrl,
        String method,
        Instant expiresAt) {
}
