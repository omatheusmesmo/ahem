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
