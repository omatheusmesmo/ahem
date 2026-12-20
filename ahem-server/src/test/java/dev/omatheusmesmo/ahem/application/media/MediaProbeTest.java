package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.support.MediaFixtures;

class MediaProbeTest {

    @TempDir
    Path tempDir;

    @Test
    void probesPngDimensions() throws Exception {
        Path file = Files.write(tempDir.resolve("sample.png"), MediaFixtures.png(1080, 1350, new byte[0]));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals("image/png", result.contentType());
        assertEquals(1080, result.width());
        assertEquals(1350, result.height());
        assertNull(result.durationMs());
    }

    @Test
    void probesJpegDimensions() throws Exception {
        Path file = Files.write(tempDir.resolve("sample.jpg"), MediaFixtures.jpeg(1920, 1080));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals("image/jpeg", result.contentType());
        assertEquals(1920, result.width());
        assertEquals(1080, result.height());
        assertNull(result.durationMs());
    }

    @Test
    void probesMp4DimensionsAndDuration() throws Exception {
        Path file = Files.write(tempDir.resolve("sample.mp4"), MediaFixtures.mp4Header(1080, 1920, 1000, 15_500));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals("video/mp4", result.contentType());
        assertEquals(1080, result.width());
        assertEquals(1920, result.height());
        assertEquals(15_500L, result.durationMs());
        assertEquals("H264", result.videoCodec());
        assertEquals("AAC", result.audioCodec());
        assertEquals(30.0, result.frameRate());
        assertEquals(30.0, result.minFrameRate());
        assertEquals(30.0, result.maxFrameRate());
        assertEquals(48_000, result.audioSampleRate());
        assertEquals(2, result.audioChannels());
    }

    @Test
    void probesQuickTimeMovieContainer() throws Exception {
        Path file = Files.write(tempDir.resolve("sample.mov"), MediaFixtures.movHeader(1080, 1920, 1000, 15_500));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals("video/quicktime", result.contentType());
        assertEquals(1080, result.width());
        assertEquals(1920, result.height());
        assertEquals(15_500L, result.durationMs());
        assertEquals("H264", result.videoCodec());
        assertEquals("AAC", result.audioCodec());
        assertEquals(30.0, result.frameRate());
        assertEquals(30.0, result.minFrameRate());
        assertEquals(30.0, result.maxFrameRate());
        assertEquals(48_000, result.audioSampleRate());
        assertEquals(2, result.audioChannels());
    }

    @Test
    void probesUnsupportedVideoAndAudioCodecsAndOutOfRangeFrameRate() throws Exception {
        Path file = Files.write(tempDir.resolve("unsupported.mp4"),
                MediaFixtures.mp4Header(1080, 1920, 1000, 15_500, "vp09", "alac", 22));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals("UNSUPPORTED", result.videoCodec());
        assertEquals("UNSUPPORTED", result.audioCodec());
        assertEquals(22.0, result.frameRate());
        assertEquals(22.0, result.minFrameRate());
        assertEquals(22.0, result.maxFrameRate());
    }

    @Test
    void probesFastAndSlowSegmentsInVariableFrameRateVideo() throws Exception {
        Path file = Files.write(tempDir.resolve("variable-frame-rate.mp4"),
                MediaFixtures.mp4HeaderWithVariableFrameRate(1080, 1920));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals(28.4375, result.frameRate());
        assertEquals(5.0, result.minFrameRate());
        assertEquals(30.0, result.maxFrameRate());
    }

    @Test
    void probesAudioSampleRateAndChannelsAboveReelLimits() throws Exception {
        Path file = Files.write(tempDir.resolve("audio-limits.mp4"),
                MediaFixtures.mp4Header(1080, 1920, 1000, 15_500, "avc1", "mp4a", 30, 48_001, 6));
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals(48_001, result.audioSampleRate());
        assertEquals(6, result.audioChannels());
    }

    @Test
    void probesPdfMagicBytes() throws Exception {
        Path file = Files.write(tempDir.resolve("slides.pdf"), MediaFixtures.pdf());
        MediaProbeResult result = MediaProbe.probe(file);

        assertEquals("application/pdf", result.contentType());
        assertNull(result.width());
        assertNull(result.height());
        assertNull(result.durationMs());
    }

    @Test
    void rejectsWrongMagicBytes() throws Exception {
        Path file = Files.write(tempDir.resolve("fake.png"), "not-a-png-file".getBytes(StandardCharsets.UTF_8));
        assertThrows(UnsupportedMediaTypeException.class, () -> MediaProbe.probe(file));
    }

    @Test
    void handlesTruncatedFilesGracefully() throws Exception {
        byte[] truncatedPng = Arrays.copyOf(MediaFixtures.png(800, 600, new byte[0]), 16);
        Path pngFile = Files.write(tempDir.resolve("truncated.png"), truncatedPng);
        MediaProbeResult pngResult = MediaProbe.probe(pngFile);
        assertEquals("image/png", pngResult.contentType());
        assertNull(pngResult.width());
        assertNull(pngResult.height());

        byte[] truncatedJpeg = Arrays.copyOf(MediaFixtures.jpeg(800, 600), 10);
        Path jpegFile = Files.write(tempDir.resolve("truncated.jpg"), truncatedJpeg);
        MediaProbeResult jpegResult = MediaProbe.probe(jpegFile);
        assertEquals("image/jpeg", jpegResult.contentType());
        assertNull(jpegResult.width());

        byte[] truncatedMp4 = Arrays.copyOf(MediaFixtures.mp4Header(1080, 1920, 1000, 5000), 32);
        Path mp4File = Files.write(tempDir.resolve("truncated.mp4"), truncatedMp4);
        MediaProbeResult mp4Result = MediaProbe.probe(mp4File);
        assertEquals("video/mp4", mp4Result.contentType());
        assertNull(mp4Result.width());
        assertNull(mp4Result.durationMs());
    }
}
