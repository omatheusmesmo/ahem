package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import jakarta.enterprise.context.ApplicationScoped;

import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
class YouTubeUploadSessionCodec {

    private final JsonMapper jsonMapper;

    YouTubeUploadSessionCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String write(YouTubeUploadSession session) {
        return jsonMapper.writeValueAsString(session);
    }

    YouTubeUploadSession read(String json) {
        return jsonMapper.readValue(json, YouTubeUploadSession.class);
    }
}
