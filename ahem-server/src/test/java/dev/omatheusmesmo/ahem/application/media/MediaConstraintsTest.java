package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

class MediaConstraintsTest {

    @Test
    void acceptsValidAssetForFormatAndRejectsViolations() {
        MediaConstraints reel = MediaConstraintPolicy.forFormat(PublicationFormat.INSTAGRAM_REEL);

        assertDoesNotThrow(() -> reel.validate(asset("video/mp4", 300_000_000L, 1080, 1920, 900_000L)));
        assertDoesNotThrow(() -> reel.validate(asset("video/quicktime", 10_000_000L, 1920, 192, 3_000L)));
        assertDoesNotThrow(() -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "H264", "AAC",
                30.0, 23.0, 60.0)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 3_200L, "H264", "AAC", 28.4375,
                        5.0, 30.0)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("application/pdf", 1000L, null, null, null)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 300L * 1024 * 1024 + 1, 1080, 1920, 30_000L)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1921, 1080, 30_000L)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 900_001L)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "VP9", "AAC", 30.0)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "H264", null, 30.0)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "H264", "AAC", 30.0, 22.99,
                        30.0)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "H264", "AAC", 30.0, 30.0,
                        60.01)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "H264", "AAC", 30.0, 30.0,
                        30.0, 48_001, 2)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 30_000L, "H264", "AAC", 30.0, 30.0,
                        30.0, 48_000, 6)));
        assertThrows(DomainException.class, () -> reel.validateItemCount(3));
    }

    @Test
    void validatesInstagramCaptionLengthAndHashtagCount() {
        MediaConstraints carousel = MediaConstraintPolicy.forFormat(PublicationFormat.INSTAGRAM_CAROUSEL);

        assertDoesNotThrow(() -> carousel.validateCaption("a".repeat(2200)));
        assertDoesNotThrow(() -> carousel.validateCaption("#tag ".repeat(30)));
        assertThrows(DomainException.class, () -> carousel.validateCaption("a".repeat(2201)));
        assertThrows(DomainException.class, () -> carousel.validateCaption("#tag ".repeat(31)));

        MediaConstraints reel = MediaConstraintPolicy.forFormat(PublicationFormat.INSTAGRAM_REEL);
        assertDoesNotThrow(() -> reel.validateCaption("a".repeat(2200)));
        assertThrows(DomainException.class, () -> reel.validateCaption("#tag ".repeat(31)));
    }

    private static MediaAsset asset(
            String contentType,
            long sizeBytes,
            Integer width,
            Integer height,
            Long durationMs) {
        return asset(contentType, sizeBytes, width, height, durationMs,
                contentType.startsWith("video/") ? "H264" : null,
                contentType.startsWith("video/") ? "AAC" : null,
                contentType.startsWith("video/") ? 30.0 : null,
                contentType.startsWith("video/") ? 30.0 : null,
                contentType.startsWith("video/") ? 30.0 : null);
    }

    private static MediaAsset asset(
            String contentType,
            long sizeBytes,
            Integer width,
            Integer height,
            Long durationMs,
            String videoCodec,
            String audioCodec,
            Double frameRate) {
        return asset(contentType, sizeBytes, width, height, durationMs, videoCodec, audioCodec,
                frameRate, frameRate, frameRate);
    }

    private static MediaAsset asset(
            String contentType,
            long sizeBytes,
            Integer width,
            Integer height,
            Long durationMs,
            String videoCodec,
            String audioCodec,
            Double frameRate,
            Double minFrameRate,
            Double maxFrameRate) {
        return asset(contentType, sizeBytes, width, height, durationMs, videoCodec, audioCodec, frameRate,
                minFrameRate, maxFrameRate, 48_000, 2);
    }

    private static MediaAsset asset(
            String contentType,
            long sizeBytes,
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
        return new MediaAsset(UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64), "clip.mp4", contentType, sizeBytes,
                width, height, durationMs, "aa/aa/" + "a".repeat(64), Instant.now(), videoCodec, audioCodec,
                frameRate, minFrameRate, maxFrameRate, audioSampleRate, audioChannels);
    }
}
