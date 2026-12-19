package dev.omatheusmesmo.ahem.support;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;

public final class MediaFixtures {

    private MediaFixtures() {
    }

    public static byte[] png(int width, int height, byte[] extraTail) {
        ByteBuffer buf = ByteBuffer.allocate(45 + extraTail.length);
        buf.put(new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A });
        buf.putInt(13);
        buf.put("IHDR".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(width);
        buf.putInt(height);
        buf.put(new byte[] { 8, 2, 0, 0, 0 });
        buf.putInt(0);
        buf.putInt(0);
        buf.put("IEND".getBytes(StandardCharsets.US_ASCII));
        buf.putInt(0);
        buf.put(extraTail);
        return buf.array();
    }

    public static byte[] transparentPng(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int areaWidth = Math.min(150, width);
        int areaHeight = Math.min(150, height);
        int left = (width - areaWidth) / 2;
        int top = (height - areaHeight) / 2;
        for (int y = top; y < top + areaHeight; y++) {
            for (int x = left; x < left + areaWidth; x++) {
                image.setRGB(x, y, 0xFFFF0000);
            }
        }
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", output)) {
                throw new IOException("PNG writer is unavailable");
            }
            return output.toByteArray();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } finally {
            image.flush();
        }
    }

    public static byte[] jpeg(int width, int height) {
        ByteBuffer buf = ByteBuffer.allocate(20);
        buf.put((byte) 0xFF).put((byte) 0xD8);
        buf.put((byte) 0xFF).put((byte) 0xE0).putShort((short) 4).putShort((short) 0);
        buf.put((byte) 0xFF).put((byte) 0xC0).putShort((short) 8).put((byte) 8);
        buf.putShort((short) height);
        buf.putShort((short) width);
        buf.put((byte) 1);
        buf.put((byte) 0xFF).put((byte) 0xD9);
        return buf.array();
    }

    public static byte[] mp4Header(int width, int height, int timescale, int duration) {
        byte[] ftyp = box("ftyp", new byte[] { 'i', 's', 'o', 'm', 0, 0, 2, 0, 'i', 's', 'o', 'm' });

        ByteBuffer mvhdBody = ByteBuffer.allocate(100);
        mvhdBody.putInt(0);
        mvhdBody.putInt(0);
        mvhdBody.putInt(0);
        mvhdBody.putInt(timescale);
        mvhdBody.putInt(duration);
        byte[] mvhd = box("mvhd", mvhdBody.array());

        ByteBuffer tkhdBody = ByteBuffer.allocate(84);
        tkhdBody.putInt(0);
        tkhdBody.position(76);
        tkhdBody.putInt(width << 16);
        tkhdBody.putInt(height << 16);
        byte[] tkhd = box("tkhd", tkhdBody.array());
        byte[] trak = box("trak", tkhd);

        byte[] moovPayload = concat(mvhd, trak);
        byte[] moov = box("moov", moovPayload);
        return concat(ftyp, moov);
    }

    public static byte[] pdf() {
        return "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] box(String type, byte[] payload) {
        ByteBuffer buf = ByteBuffer.allocate(8 + payload.length);
        buf.putInt(8 + payload.length);
        buf.put(type.getBytes(StandardCharsets.US_ASCII));
        buf.put(payload);
        return buf.array();
    }

    private static byte[] concat(byte[] first, byte[] second) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(first.length + second.length);
        out.writeBytes(first);
        out.writeBytes(second);
        return out.toByteArray();
    }
}
