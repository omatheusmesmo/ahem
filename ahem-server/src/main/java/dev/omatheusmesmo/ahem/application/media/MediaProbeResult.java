package dev.omatheusmesmo.ahem.application.media;

import java.util.Objects;

public record MediaProbeResult(String contentType, Integer width, Integer height, Long durationMs) {

    public MediaProbeResult {
        Objects.requireNonNull(contentType, "contentType");
    }
}
