package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonProperty;

public record LinkedInVideoSession(
        String videoUrn,
        String uploadToken,
        List<UploadInstruction> instructions,
        UUID mediaAssetId,
        @JsonProperty("uploadRestartCount") int uploadRestartCount) {

    LinkedInVideoSession withRestart() {
        return new LinkedInVideoSession(videoUrn, uploadToken, instructions, mediaAssetId, uploadRestartCount + 1);
    }

    public record UploadInstruction(String uploadUrl, long firstByte, long lastByte) {
    }
}
