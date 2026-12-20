package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import jakarta.enterprise.context.ApplicationScoped;

import io.hyperfoil.tools.jjq.mapper.JqMapper;

@ApplicationScoped
class YouTubeUploadSessionCodec {

    private final JqMapper jsonMapper;

    YouTubeUploadSessionCodec(JqMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    String write(YouTubeUploadSession session) {
        return jsonMapper.toJson(session);
    }

    YouTubeUploadSession read(String json) {
        return jsonMapper.fromJson(json, YouTubeUploadSession.class);
    }
}
