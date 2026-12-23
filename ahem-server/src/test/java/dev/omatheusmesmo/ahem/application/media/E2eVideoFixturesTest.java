package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.support.MediaFixtures;

class E2eVideoFixturesTest {

    private static final String VIDEO_DAY = "e2e/fixture-kit/native-e2e-series/02-video-day";

    @Test
    void linkedInVideoFixtureSatisfiesLinkedInVideoRules() throws IOException {
        assertFixtureSatisfies("01-linkedin-video/video.mp4", 1920, 1080, PublicationFormat.LINKEDIN_VIDEO);
    }

    @Test
    void instagramReelFixtureSatisfiesInstagramReelRules() throws IOException {
        assertFixtureSatisfies("02-instagram-reel/reel.mp4", 1080, 1920, PublicationFormat.INSTAGRAM_REEL);
    }

    @Test
    void youTubeShortFixtureSatisfiesYouTubeShortRules() throws IOException {
        assertFixtureSatisfies("03-youtube-short/short.mp4", 1080, 1920, PublicationFormat.YOUTUBE_SHORT);
    }

    private static void assertFixtureSatisfies(String relativePath, int width, int height, PublicationFormat format)
            throws IOException {
        Path file = videoDayDirectory().resolve(relativePath);
        byte[] committed = Files.readAllBytes(file);
        assertArrayEquals(MediaFixtures.mp4Header(width, height, 1000, 6000, "avc1", "mp4a", 30, 48_000, 2),
                committed, file + " differs from MediaFixtures.mp4Header(" + width + ", " + height
                        + ", 1000, 6000, \"avc1\", \"mp4a\", 30, 48000, 2); regenerate it from that call");
        MediaProbeResult probe = MediaProbe.probe(file);
        MediaAsset asset = asset(probe, committed.length);

        assertEquals(width, asset.width());
        assertEquals(height, asset.height());
        assertDoesNotThrow(() -> MediaConstraintPolicy.forFormat(format).validate(asset));
    }

    private static MediaAsset asset(MediaProbeResult probe, long sizeBytes) {
        return new MediaAsset(UUID.randomUUID(), UUID.randomUUID(), "0".repeat(64), "fixture.mp4", probe.contentType(),
                sizeBytes,
                probe.width(), probe.height(), probe.durationMs(), "fixture", Instant.EPOCH,
                probe.videoCodec(), probe.audioCodec(), probe.frameRate(), probe.minFrameRate(),
                probe.maxFrameRate(), probe.audioSampleRate(), probe.audioChannels());
    }

    private static Path videoDayDirectory() {
        Path start = Path.of("").toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(VIDEO_DAY);
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Cannot find " + VIDEO_DAY + " above " + start);
    }
}
