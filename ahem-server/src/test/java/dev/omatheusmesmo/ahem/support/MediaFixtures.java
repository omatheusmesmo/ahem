package dev.omatheusmesmo.ahem.support;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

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

    /** A PNG with real image data, different on every call. */
    public static byte[] slidePng(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < Math.min(64, width); x++) {
            image.setRGB(x, 0, ThreadLocalRandom.current().nextInt());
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

    /** Only the headers of a JPEG with this many colour components and, optionally, an EXIF orientation. */
    public static byte[] jpegHeader(int components, int orientation, byte[] extraTail) {
        ByteBuffer buf = ByteBuffer.allocate(50 + 3 * components + extraTail.length);
        buf.put((byte) 0xFF).put((byte) 0xD8);
        if (orientation > 1) {
            buf.put((byte) 0xFF).put((byte) 0xE1).putShort((short) 34);
            buf.put("Exif\0\0MM".getBytes(StandardCharsets.US_ASCII));
            buf.putShort((short) 42).putInt(8).putShort((short) 1);
            buf.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation);
            buf.putShort((short) 0).putInt(0);
        }
        buf.put((byte) 0xFF).put((byte) 0xC0).putShort((short) (8 + 3 * components)).put((byte) 8);
        buf.putShort((short) 1350).putShort((short) 1080).put((byte) components);
        buf.position(buf.position() + 3 * components);
        buf.put((byte) 0xFF).put((byte) 0xD9);
        buf.put(extraTail);
        return Arrays.copyOf(buf.array(), buf.position());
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
        return videoHeader("isom", width, height, timescale, duration);
    }

    public static byte[] mp4Header(int width, int height, int timescale, int duration,
            String videoCodec, String audioCodec, int frameRate) {
        return mp4Header(width, height, timescale, duration, videoCodec, audioCodec, frameRate, 48_000, 2);
    }

    public static byte[] mp4Header(int width, int height, int timescale, int duration, String videoCodec,
            String audioCodec, int frameRate, int audioSampleRate, int audioChannels) {
        return videoHeader("isom", width, height, timescale, duration, videoCodec, audioCodec, frameRate,
                audioSampleRate, audioChannels);
    }

    public static byte[] mp4HeaderWithVariableFrameRate(int width, int height) {
        return videoHeader("isom", width, height, 1000, 3200, "avc1", "mp4a", 30, 48_000, 2,
                new int[] { 90, 1 }, new int[] { 1000, 6000 });
    }

    public static byte[] movHeader(int width, int height, int timescale, int duration) {
        return videoHeader("qt  ", width, height, timescale, duration);
    }

    private static byte[] videoHeader(String brand, int width, int height, int timescale, int duration) {
        return videoHeader(brand, width, height, timescale, duration, "avc1", "mp4a", 30);
    }

    private static byte[] videoHeader(String brand, int width, int height, int timescale, int duration,
            String videoCodec, String audioCodec, int frameRate) {
        return videoHeader(brand, width, height, timescale, duration, videoCodec, audioCodec, frameRate, 48_000, 2);
    }

    private static byte[] videoHeader(String brand, int width, int height, int timescale, int duration,
            String videoCodec, String audioCodec, int frameRate, int audioSampleRate, int audioChannels) {
        double durationSeconds = (double) duration / timescale;
        int samples = Math.max(1, (int) Math.round(durationSeconds * frameRate));
        return videoHeader(brand, width, height, timescale, duration, videoCodec, audioCodec, frameRate,
                audioSampleRate, audioChannels, new int[] { samples }, new int[] { 1000 });
    }

    private static byte[] videoHeader(String brand, int width, int height, int timescale, int duration,
            String videoCodec, String audioCodec, int frameRate, int audioSampleRate, int audioChannels,
            int[] sampleCounts, int[] sampleDeltas) {
        byte[] ftyp = box("ftyp", new byte[] { (byte) brand.charAt(0), (byte) brand.charAt(1),
                (byte) brand.charAt(2), (byte) brand.charAt(3), 0, 0, 2, 0, 'i', 's', 'o', 'm' });

        ByteBuffer mvhdBody = ByteBuffer.allocate(100);
        mvhdBody.putInt(0);
        mvhdBody.putInt(0);
        mvhdBody.putInt(0);
        mvhdBody.putInt(timescale);
        mvhdBody.putInt(duration);
        byte[] mvhd = box("mvhd", mvhdBody.array());

        int samples = Arrays.stream(sampleCounts).sum();
        int videoDuration = 0;
        for (int index = 0; index < sampleCounts.length; index++) {
            videoDuration += sampleCounts[index] * sampleDeltas[index];
        }
        int trackTimescale = frameRate * 1000;
        byte[] videoStsd = sampleDescription("vide", videoCodec);
        byte[] videoStts = sampleTiming(sampleCounts, sampleDeltas);
        byte[] videoTrack = track("vide", width, height, trackTimescale, videoDuration,
                concat(videoStsd, videoStts));
        byte[] audioStsd = sampleDescription("soun", audioCodec, audioSampleRate, audioChannels);
        byte[] audioTrack = track("soun", 0, 0, 48_000,
                (int) Math.round((double) videoDuration / trackTimescale * 48_000), audioStsd);

        byte[] moovPayload = concat(concat(mvhd, videoTrack), audioTrack);
        byte[] moov = box("moov", moovPayload);
        return concat(ftyp, moov);
    }

    private static byte[] track(String handler, int width, int height, int timescale, int duration, byte[] sampleTable) {
        ByteBuffer tkhdBody = ByteBuffer.allocate(84);
        tkhdBody.putInt(0);
        tkhdBody.position(76);
        tkhdBody.putInt(width << 16);
        tkhdBody.putInt(height << 16);
        byte[] tkhd = box("tkhd", tkhdBody.array());

        ByteBuffer mdhdBody = ByteBuffer.allocate(24);
        mdhdBody.putInt(0);
        mdhdBody.putInt(0);
        mdhdBody.putInt(0);
        mdhdBody.putInt(timescale);
        mdhdBody.putInt(duration);
        mdhdBody.putShort((short) 0);
        mdhdBody.putShort((short) 0);
        byte[] mdhd = box("mdhd", mdhdBody.array());
        ByteBuffer hdlrBody = ByteBuffer.allocate(12);
        hdlrBody.putInt(0);
        hdlrBody.putInt(0);
        hdlrBody.put(handler.getBytes(StandardCharsets.US_ASCII));
        byte[] hdlr = box("hdlr", hdlrBody.array());
        byte[] minf = box("minf", box("stbl", sampleTable));
        byte[] mdia = box("mdia", concat(concat(mdhd, hdlr), minf));
        return box("trak", concat(tkhd, mdia));
    }

    private static byte[] sampleDescription(String handler, String codec) {
        return sampleDescription(handler, codec, 48_000, 2);
    }

    private static byte[] sampleDescription(String handler, String codec, int audioSampleRate, int audioChannels) {
        ByteBuffer stsdHeader = ByteBuffer.allocate(8);
        stsdHeader.putInt(0);
        stsdHeader.putInt(1);
        byte[] sampleEntry;
        if ("vide".equals(handler)) {
            sampleEntry = box(codec, new byte[78]);
        } else if ("mp4a".equals(codec)) {
            ByteBuffer audioSample = ByteBuffer.allocate(28);
            audioSample.position(16);
            audioSample.putShort((short) audioChannels);
            audioSample.putShort((short) 16);
            audioSample.putShort((short) 0);
            audioSample.putShort((short) 0);
            audioSample.putInt(audioSampleRate << 16);
            byte[] esds = box("esds", concat(new byte[4], new byte[] {
                    0x03, 0x16, 0, 1, 0,
                    0x04, 0x0D, 0x40, 0x15, 0, 0, 0, 0, 0, 3, (byte) 0xE8, 0, 0, 3, (byte) 0xE8,
                    0x05, 0x02, 0x12, 0x10
            }));
            sampleEntry = box(codec, concat(audioSample.array(), esds));
        } else {
            sampleEntry = box(codec, new byte[28]);
        }
        return box("stsd", concat(stsdHeader.array(), sampleEntry));
    }

    private static byte[] sampleTiming(int[] sampleCounts, int[] sampleDeltas) {
        ByteBuffer stts = ByteBuffer.allocate(8 + sampleCounts.length * 8);
        stts.putInt(0);
        stts.putInt(sampleCounts.length);
        for (int index = 0; index < sampleCounts.length; index++) {
            stts.putInt(sampleCounts[index]);
            stts.putInt(sampleDeltas[index]);
        }
        return box("stts", stts.array());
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
