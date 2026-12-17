package dev.omatheusmesmo.ahem.application.media;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/**
 * Inspects media files on disk using {@link FileChannel} and {@link ByteBuffer} without loading the
 * file into memory or relying on {@code java.awt} / {@code javax.imageio}.
 */
public final class MediaProbe {

    private static final String PNG = "image/png";
    private static final String JPEG = "image/jpeg";
    private static final String MP4 = "video/mp4";
    private static final String PDF = "application/pdf";

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final Set<String> NON_VIDEO_FTYP_BRANDS = Set.of(
            "avif", "avis", "heic", "heix", "hevc", "hevx", "mif1", "msf1");

    private static final int MAX_JPEG_MARKERS = 10_000;
    private static final int MAX_MP4_BOXES = 10_000;

    private MediaProbe() {
    }

    public static MediaProbeResult probe(Path file) {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = channel.size();
            String contentType = detectContentType(channel, size);
            return switch (contentType) {
                case PNG -> probePng(channel, size);
                case JPEG -> probeJpeg(channel, size);
                case MP4 -> probeMp4(channel, size);
                case PDF -> new MediaProbeResult(PDF, null, null, null);
                default -> throw new UnsupportedMediaTypeException("Unsupported media type: " + contentType);
            };
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to inspect media file", failure);
        }
    }

    private static String detectContentType(FileChannel channel, long size) throws IOException {
        if (size < 3) {
            throw new UnsupportedMediaTypeException("Unsupported or empty media file");
        }
        int headerLen = (int) Math.min(16, size);
        ByteBuffer header = ByteBuffer.allocate(headerLen);
        readFullyAt(channel, header, 0);
        header.flip();
        byte[] bytes = new byte[headerLen];
        header.get(bytes);

        if (startsWith(bytes, PNG_SIGNATURE)) {
            return PNG;
        }
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return JPEG;
        }
        if (bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F'
                && bytes[4] == '-') {
            return PDF;
        }
        if (bytes.length >= 12 && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p') {
            String brand = new String(bytes, 8, 4, StandardCharsets.US_ASCII);
            if (!NON_VIDEO_FTYP_BRANDS.contains(brand)) {
                return MP4;
            }
        }
        throw new UnsupportedMediaTypeException(
                "Unsupported media format: expected PNG, JPEG, MP4, or PDF");
    }

    private static MediaProbeResult probePng(FileChannel channel, long size) throws IOException {
        if (size < 24) {
            return new MediaProbeResult(PNG, null, null, null);
        }
        ByteBuffer buffer = ByteBuffer.allocate(16);
        readFullyAt(channel, buffer, 8);
        buffer.flip();
        int chunkLength = buffer.getInt();
        byte[] chunkType = new byte[4];
        buffer.get(chunkType);
        int width = buffer.getInt();
        int height = buffer.getInt();
        if (chunkLength < 8 || !"IHDR".equals(new String(chunkType, StandardCharsets.US_ASCII))
                || width <= 0 || height <= 0) {
            return new MediaProbeResult(PNG, null, null, null);
        }
        return new MediaProbeResult(PNG, width, height, null);
    }

    private static MediaProbeResult probeJpeg(FileChannel channel, long size) throws IOException {
        long pos = 2;
        ByteBuffer twoBytes = ByteBuffer.allocate(2);
        ByteBuffer oneByte = ByteBuffer.allocate(1);
        ByteBuffer sof = ByteBuffer.allocate(5);

        for (int i = 0; i < MAX_JPEG_MARKERS && pos < size; i++) {
            int b = readUnsignedByte(channel, oneByte, pos++);
            if (b < 0) {
                break;
            }
            if (b != 0xFF) {
                continue;
            }
            int marker;
            do {
                if (pos >= size) {
                    return new MediaProbeResult(JPEG, null, null, null);
                }
                marker = readUnsignedByte(channel, oneByte, pos++);
            } while (marker == 0xFF);

            if (marker < 0 || marker == 0xD9 || marker == 0xDA) {
                break;
            }
            if (marker == 0x00 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD8)) {
                continue;
            }
            if (pos + 2 > size) {
                break;
            }
            int segmentLength = readUnsignedShort(channel, twoBytes, pos);
            if (segmentLength < 2) {
                break;
            }
            if (isSofMarker(marker)) {
                if (pos + 7 > size || segmentLength < 7) {
                    break;
                }
                sof.clear();
                readFullyAt(channel, sof, pos + 2);
                sof.flip();
                sof.get();
                int height = sof.getShort() & 0xFFFF;
                int width = sof.getShort() & 0xFFFF;
                if (width > 0 && height > 0) {
                    return new MediaProbeResult(JPEG, width, height, null);
                }
                break;
            }
            pos += segmentLength;
        }
        return new MediaProbeResult(JPEG, null, null, null);
    }

    private static boolean isSofMarker(int marker) {
        return (marker >= 0xC0 && marker <= 0xC3)
                || (marker >= 0xC5 && marker <= 0xC7)
                || (marker >= 0xC9 && marker <= 0xCB)
                || (marker >= 0xCD && marker <= 0xCF);
    }

    private static MediaProbeResult probeMp4(FileChannel channel, long size) throws IOException {
        Mp4Metadata metadata = new Mp4Metadata();
        scanMp4Boxes(channel, 0, size, 0, metadata);
        return new MediaProbeResult(MP4, metadata.width, metadata.height, metadata.durationMs);
    }

    private static void scanMp4Boxes(
            FileChannel channel,
            long start,
            long end,
            int depth,
            Mp4Metadata metadata) throws IOException {
        if (depth > 4) {
            return;
        }
        ByteBuffer header = ByteBuffer.allocate(8);
        ByteBuffer ext = ByteBuffer.allocate(8);
        long pos = start;
        for (int i = 0; i < MAX_MP4_BOXES && pos + 8 <= end; i++) {
            header.clear();
            readFullyAt(channel, header, pos);
            header.flip();
            long boxSize = Integer.toUnsignedLong(header.getInt());
            byte[] typeBytes = new byte[4];
            header.get(typeBytes);
            String type = new String(typeBytes, StandardCharsets.US_ASCII);

            long headerSize = 8;
            if (boxSize == 1) {
                if (pos + 16 > end) {
                    break;
                }
                ext.clear();
                readFullyAt(channel, ext, pos + 8);
                ext.flip();
                boxSize = ext.getLong();
                headerSize = 16;
            } else if (boxSize == 0) {
                boxSize = end - pos;
            }
            if (boxSize < headerSize) {
                break;
            }
            long boxEnd = Math.min(end, pos + boxSize);
            long payloadStart = pos + headerSize;
            long payloadEnd = Math.min(boxEnd, end);

            if ("moov".equals(type) || "trak".equals(type)) {
                scanMp4Boxes(channel, payloadStart, payloadEnd, depth + 1, metadata);
            } else if ("mvhd".equals(type) && metadata.durationMs == null) {
                metadata.durationMs = parseMvhdDuration(channel, payloadStart, payloadEnd);
            } else if ("tkhd".equals(type) && metadata.width == null) {
                parseTkhdDimensions(channel, payloadStart, payloadEnd, metadata);
            }

            if (boxEnd <= pos) {
                break;
            }
            pos = boxEnd;
        }
    }

    private static Long parseMvhdDuration(FileChannel channel, long start, long end) throws IOException {
        if (start + 4 > end) {
            return null;
        }
        ByteBuffer one = ByteBuffer.allocate(1);
        int version = readUnsignedByte(channel, one, start);
        if (version == 0) {
            if (start + 20 > end) {
                return null;
            }
            ByteBuffer buf = ByteBuffer.allocate(8);
            readFullyAt(channel, buf, start + 12);
            buf.flip();
            long timescale = Integer.toUnsignedLong(buf.getInt());
            long duration = Integer.toUnsignedLong(buf.getInt());
            if (timescale == 0 || duration == 0xFFFFFFFFL) {
                return null;
            }
            return (duration * 1000L) / timescale;
        }
        if (version == 1) {
            if (start + 32 > end) {
                return null;
            }
            ByteBuffer buf = ByteBuffer.allocate(12);
            readFullyAt(channel, buf, start + 20);
            buf.flip();
            long timescale = Integer.toUnsignedLong(buf.getInt());
            long duration = buf.getLong();
            if (timescale == 0 || duration < 0) {
                return null;
            }
            return (duration * 1000L) / timescale;
        }
        return null;
    }

    private static void parseTkhdDimensions(
            FileChannel channel,
            long start,
            long end,
            Mp4Metadata metadata) throws IOException {
        if (start + 4 > end) {
            return;
        }
        ByteBuffer one = ByteBuffer.allocate(1);
        int version = readUnsignedByte(channel, one, start);
        long widthOffset;
        if (version == 0) {
            widthOffset = start + 76;
        } else if (version == 1) {
            widthOffset = start + 88;
        } else {
            return;
        }
        if (widthOffset + 8 > end) {
            return;
        }
        ByteBuffer buf = ByteBuffer.allocate(8);
        readFullyAt(channel, buf, widthOffset);
        buf.flip();
        int width = (int) (Integer.toUnsignedLong(buf.getInt()) >>> 16);
        int height = (int) (Integer.toUnsignedLong(buf.getInt()) >>> 16);
        if (width > 0 && height > 0) {
            metadata.width = width;
            metadata.height = height;
        }
    }

    private static int readUnsignedByte(FileChannel channel, ByteBuffer buf, long pos) throws IOException {
        buf.clear();
        int read = readAt(channel, buf, pos);
        if (read < 1) {
            return -1;
        }
        buf.flip();
        return buf.get() & 0xFF;
    }

    private static int readUnsignedShort(FileChannel channel, ByteBuffer buf, long pos) throws IOException {
        buf.clear();
        readFullyAt(channel, buf, pos);
        buf.flip();
        return buf.getShort() & 0xFFFF;
    }

    private static int readAt(FileChannel channel, ByteBuffer buf, long pos) throws IOException {
        int total = 0;
        while (buf.hasRemaining()) {
            int n = channel.read(buf, pos + total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    private static void readFullyAt(FileChannel channel, ByteBuffer buf, long pos) throws IOException {
        int total = readAt(channel, buf, pos);
        if (total < buf.capacity()) {
            throw new IOException("Unexpected end of file while probing media metadata");
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static final class Mp4Metadata {
        Integer width;
        Integer height;
        Long durationMs;
    }
}
