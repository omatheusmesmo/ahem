package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.List;
import java.util.UUID;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

@JqMapped
public record LinkedInVideoSession(
        String videoUrn,
        String uploadToken,
        List<UploadInstruction> instructions,
        UUID mediaAssetId,
        int uploadRestartCount) {

    LinkedInVideoSession withRestart() {
        return new LinkedInVideoSession(videoUrn, uploadToken, instructions, mediaAssetId, uploadRestartCount + 1);
    }

    @JqMapped
    public record UploadInstruction(String uploadUrl, long firstByte, long lastByte) {
    }
}
