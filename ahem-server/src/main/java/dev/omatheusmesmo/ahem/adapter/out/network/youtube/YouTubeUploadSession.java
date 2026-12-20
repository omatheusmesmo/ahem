package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.util.UUID;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

@JqMapped
public record YouTubeUploadSession(
        String sessionUri,
        UUID mediaAssetId,
        UUID thumbnailAssetId,
        long totalBytes,
        String contentType,
        String requestedPrivacy) {
}
