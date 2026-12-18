package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInVideosApiClient.InitializeVideoUploadValue;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
class LinkedInVideoSessionCodec {

    private final JsonMapper jsonMapper;

    LinkedInVideoSessionCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String write(LinkedInVideoSession session) {
        return jsonMapper.writeValueAsString(session);
    }

    LinkedInVideoSession read(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("Missing LinkedIn video session state");
        }
        return jsonMapper.readValue(json, LinkedInVideoSession.class);
    }

    static LinkedInVideoSession fromInitializeResponse(InitializeVideoUploadValue value, java.util.UUID mediaAssetId) {
        if (value == null || value.video() == null || value.uploadInstructions() == null) {
            throw new IllegalStateException("LinkedIn initialize video returned incomplete data");
        }
        java.util.List<LinkedInVideoSession.UploadInstruction> instructions = value.uploadInstructions().stream()
                .map(i -> new LinkedInVideoSession.UploadInstruction(i.uploadUrl(), i.firstByte(), i.lastByte()))
                .toList();
        return new LinkedInVideoSession(value.video(), value.uploadToken(), instructions, mediaAssetId, 0);
    }
}
