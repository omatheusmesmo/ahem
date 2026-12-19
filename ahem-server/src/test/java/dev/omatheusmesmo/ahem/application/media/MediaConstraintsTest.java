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

        assertDoesNotThrow(() -> reel.validate(asset("video/mp4", 10_000_000L, 1080, 1920, 30_000L)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("application/pdf", 1000L, null, null, null)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1920, 1080, 30_000L)));
        assertThrows(DomainException.class,
                () -> reel.validate(asset("video/mp4", 1000L, 1080, 1920, 120_000L)));
        assertThrows(DomainException.class, () -> reel.validateItemCount(3));
    }

    @Test
    void validatesInstagramCaptionLengthAndHashtagCount() {
        MediaConstraints carousel = MediaConstraintPolicy.forFormat(PublicationFormat.INSTAGRAM_CAROUSEL);

        assertDoesNotThrow(() -> carousel.validateCaption("a".repeat(2200)));
        assertDoesNotThrow(() -> carousel.validateCaption("#tag ".repeat(30)));
        assertThrows(DomainException.class, () -> carousel.validateCaption("a".repeat(2201)));
        assertThrows(DomainException.class, () -> carousel.validateCaption("#tag ".repeat(31)));
    }

    private static MediaAsset asset(
            String contentType,
            long sizeBytes,
            Integer width,
            Integer height,
            Long durationMs) {
        return new MediaAsset(UUID.randomUUID(), "a".repeat(64), "clip.mp4", contentType, sizeBytes,
                width, height, durationMs, "aa/aa/" + "a".repeat(64), Instant.now());
    }
}
