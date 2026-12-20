package dev.omatheusmesmo.ahem.application.media;

import java.util.Objects;

public record MediaProbeResult(
        String contentType,
        Integer width,
        Integer height,
        Long durationMs,
        String videoCodec,
        String audioCodec,
        Double frameRate,
        Double minFrameRate,
        Double maxFrameRate,
        Integer audioSampleRate,
        Integer audioChannels) {

    public MediaProbeResult(String contentType, Integer width, Integer height, Long durationMs) {
        this(contentType, width, height, durationMs, null, null, null, null, null, null, null);
    }

    public MediaProbeResult {
        Objects.requireNonNull(contentType, "contentType");
    }
}
