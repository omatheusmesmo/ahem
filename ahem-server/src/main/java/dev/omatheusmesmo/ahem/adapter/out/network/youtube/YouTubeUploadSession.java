package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.util.UUID;

public record YouTubeUploadSession(
        String sessionUri,
        UUID mediaAssetId,
        UUID thumbnailAssetId,
        long totalBytes,
        String contentType,
        String requestedPrivacy) {
}
