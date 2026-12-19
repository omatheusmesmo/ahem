package dev.omatheusmesmo.ahem.adapter.out.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AwtImageTranscoderTest {

    @TempDir
    Path tempDir;

    @Test
    void flattensTransparencyAndWritesJpegWithExpectedDimensions() throws IOException {
        Path png = tempDir.resolve("slide.png");
        Path jpeg = tempDir.resolve("slide.jpg");
        BufferedImage source = new BufferedImage(1080, 1350, BufferedImage.TYPE_INT_ARGB);
        for (int y = 600; y < 750; y++) {
            for (int x = 465; x < 615; x++) {
                source.setRGB(x, y, 0xFFFF0000);
            }
        }
        assertTrue(ImageIO.write(source, "png", png.toFile()));
        source.flush();

        var result = new AwtImageTranscoder(Color.WHITE, 0.92).transcodePngToJpeg(png, jpeg);

        assertEquals(1080, result.width());
        assertEquals(1350, result.height());
        BufferedImage decoded = ImageIO.read(jpeg.toFile());
        assertNotNull(decoded);
        assertEquals(1080, decoded.getWidth());
        assertEquals(1350, decoded.getHeight());
        byte[] jpegBytes = Files.readAllBytes(jpeg);
        assertTrue(containsMarker(jpegBytes, 0xC0));
        assertFalse(containsMarker(jpegBytes, 0xC2));
        assertNear(Color.WHITE, new Color(decoded.getRGB(0, 0)));
        assertNear(Color.RED, new Color(decoded.getRGB(540, 675)));
        decoded.flush();
    }

    private static void assertNear(Color expected, Color actual) {
        assertTrue(Math.abs(expected.getRed() - actual.getRed()) < 20);
        assertTrue(Math.abs(expected.getGreen() - actual.getGreen()) < 20);
        assertTrue(Math.abs(expected.getBlue() - actual.getBlue()) < 20);
    }

    private static boolean containsMarker(byte[] jpeg, int expectedMarker) {
        for (int i = 0; i < jpeg.length - 1; i++) {
            if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == expectedMarker) {
                return true;
            }
        }
        return false;
    }
}
