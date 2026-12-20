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
    private static final String MOV = "video/quicktime";
    private static final String PDF = "application/pdf";

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final Set<String> NON_VIDEO_FTYP_BRANDS = Set.of(
            "avif", "avis", "heic", "heix", "hevc", "hevx", "mif1", "msf1");
    private static final Set<String> MP4_CONTAINER_BOXES = Set.of("moov", "mdia", "minf", "stbl");
    private static final Set<Integer> AAC_OBJECT_TYPES = Set.of(0x40, 0x66, 0x67, 0x68);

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
                case MP4, MOV -> probeMp4(channel, size, contentType);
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
            if ("qt  ".equals(brand)) {
                return MOV;
            }
            if (!NON_VIDEO_FTYP_BRANDS.contains(brand)) {
                return MP4;
            }
        }
        throw new UnsupportedMediaTypeException(
                "Unsupported media format: expected PNG, JPEG, MP4, MOV, or PDF");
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

    private static MediaProbeResult probeMp4(FileChannel channel, long size, String contentType) throws IOException {
        Mp4Metadata metadata = new Mp4Metadata();
        scanMp4Boxes(channel, 0, size, 0, metadata, null);
        return new MediaProbeResult(contentType, metadata.width, metadata.height, metadata.durationMs,
                metadata.videoCodec, metadata.audioCodec, metadata.frameRate, metadata.minFrameRate,
                metadata.maxFrameRate, metadata.audioSampleRate, metadata.audioChannels);
    }

    private static void scanMp4Boxes(
            FileChannel channel,
            long start,
            long end,
            int depth,
            Mp4Metadata metadata,
            Mp4Track track) throws IOException {
        if (depth > 8) {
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

            if ("trak".equals(type)) {
                Mp4Track childTrack = new Mp4Track();
                scanMp4Boxes(channel, payloadStart, payloadEnd, depth + 1, metadata, childTrack);
                metadata.addTrack(childTrack);
            } else if (MP4_CONTAINER_BOXES.contains(type)) {
                scanMp4Boxes(channel, payloadStart, payloadEnd, depth + 1, metadata, track);
            } else if ("mvhd".equals(type) && metadata.durationMs == null) {
                metadata.durationMs = parseMvhdDuration(channel, payloadStart, payloadEnd);
            } else if ("tkhd".equals(type) && metadata.width == null) {
                parseTkhdDimensions(channel, payloadStart, payloadEnd, metadata);
            } else if ("hdlr".equals(type) && track != null) {
                track.handler = parseHandler(channel, payloadStart, payloadEnd);
            } else if ("mdhd".equals(type) && track != null) {
                track.timescale = parseMdhdTimescale(channel, payloadStart, payloadEnd);
            } else if ("stsd".equals(type) && track != null) {
                parseSampleDescriptions(channel, payloadStart, payloadEnd, track, depth + 1);
            } else if ("stts".equals(type) && track != null && "vide".equals(track.handler)) {
                parseSampleTiming(channel, payloadStart, payloadEnd, track);
            }

            if (boxEnd <= pos) {
                break;
            }
            pos = boxEnd;
        }
    }

    private static String parseHandler(FileChannel channel, long start, long end) throws IOException {
        if (start + 12 > end) {
            return null;
        }
        return readType(channel, start + 8);
    }

    private static Long parseMdhdTimescale(FileChannel channel, long start, long end) throws IOException {
        if (start + 4 > end) {
            return null;
        }
        ByteBuffer one = ByteBuffer.allocate(1);
        int version = readUnsignedByte(channel, one, start);
        long offset = version == 0 ? start + 12 : version == 1 ? start + 20 : -1;
        if (offset < 0 || offset + 4 > end) {
            return null;
        }
        long timescale = readUnsignedInt(channel, offset, end);
        return timescale > 0 ? timescale : null;
    }

    private static void parseSampleDescriptions(FileChannel channel, long start, long end, Mp4Track track,
            int depth) throws IOException {
        if (start + 8 > end) {
            return;
        }
        long entryCount = readUnsignedInt(channel, start + 4, end);
        long pos = start + 8;
        for (long index = 0; index < entryCount && index < MAX_MP4_BOXES && pos + 8 <= end; index++) {
            long entrySize = readUnsignedInt(channel, pos, end);
            String entryType = readType(channel, pos + 4);
            long entryEnd = pos + entrySize;
            if (entrySize < 8 || entryEnd > end) {
                return;
            }
            if ("vide".equals(track.handler)) {
                track.addVideoCodec(videoCodec(entryType));
            } else if ("soun".equals(track.handler)) {
                track.addAudioMetadata(audioMetadata(channel, entryType, pos, entryEnd, depth));
            }
            pos = entryEnd;
        }
    }

    private static String videoCodec(String entryType) {
        return switch (entryType) {
            case "avc1", "avc3" -> "H264";
            case "hvc1", "hev1" -> "HEVC";
            default -> "UNSUPPORTED";
        };
    }

    private static AudioMetadata audioMetadata(FileChannel channel, String entryType, long entryStart, long entryEnd,
            int depth) throws IOException {
        Integer channels = null;
        Integer sampleRate = null;
        if (entryStart + 36 <= entryEnd) {
            ByteBuffer shortBuffer = ByteBuffer.allocate(2);
            channels = readUnsignedShort(channel, shortBuffer, entryStart + 24);
            long fixedSampleRate = readUnsignedInt(channel, entryStart + 32, entryEnd);
            long rate = fixedSampleRate >>> 16;
            if (rate > 0 && rate <= Integer.MAX_VALUE) {
                sampleRate = (int) rate;
            }
        }
        if (!"mp4a".equals(entryType) || entryStart + 18 > entryEnd) {
            return new AudioMetadata("UNSUPPORTED", sampleRate, channels);
        }
        ByteBuffer versionBuffer = ByteBuffer.allocate(2);
        int version = readUnsignedShort(channel, versionBuffer, entryStart + 16);
        long childrenStart = switch (version) {
            case 0 -> entryStart + 36;
            case 1 -> entryStart + 52;
            case 2 -> entryStart + 72;
            default -> entryEnd;
        };
        Integer objectType = findEsdsObjectType(channel, childrenStart, entryEnd, depth);
        String codec = objectType != null && AAC_OBJECT_TYPES.contains(objectType) ? "AAC" : "UNSUPPORTED";
        return new AudioMetadata(codec, sampleRate, channels);
    }

    private static Integer findEsdsObjectType(FileChannel channel, long start, long end, int depth) throws IOException {
        if (depth > 8) {
            return null;
        }
        long pos = start;
        for (int index = 0; index < MAX_MP4_BOXES && pos + 8 <= end; index++) {
            long boxSize = readUnsignedInt(channel, pos, end);
            String type = readType(channel, pos + 4);
            if (boxSize < 8 || pos + boxSize > end) {
                return null;
            }
            long payloadStart = pos + 8;
            long boxEnd = pos + boxSize;
            if ("esds".equals(type)) {
                return parseEsdsObjectType(channel, payloadStart, boxEnd);
            }
            if ("wave".equals(type) || "sinf".equals(type) || "schi".equals(type)) {
                Integer nested = findEsdsObjectType(channel, payloadStart, boxEnd, depth + 1);
                if (nested != null) {
                    return nested;
                }
            }
            pos = boxEnd;
        }
        return null;
    }

    private static Integer parseEsdsObjectType(FileChannel channel, long start, long end) throws IOException {
        return parseDescriptors(channel, start + 4, end, 0);
    }

    private static Integer parseDescriptors(FileChannel channel, long start, long end, int depth) throws IOException {
        if (depth > 4) {
            return null;
        }
        long pos = start;
        while (pos < end) {
            int tag = readUnsignedByte(channel, ByteBuffer.allocate(1), pos++);
            Descriptor descriptor = readDescriptor(channel, pos, end);
            if (tag < 0 || descriptor == null) {
                return null;
            }
            if (tag == 0x04 && descriptor.dataStart() < descriptor.end()) {
                return readUnsignedByte(channel, ByteBuffer.allocate(1), descriptor.dataStart());
            }
            if (tag == 0x03) {
                if (descriptor.dataStart() + 3 > descriptor.end()) {
                    return null;
                }
                long nestedStart = descriptor.dataStart() + 3;
                int flags = readUnsignedByte(channel, ByteBuffer.allocate(1), descriptor.dataStart() + 2);
                if (flags < 0) {
                    return null;
                }
                if ((flags & 0x80) != 0) {
                    nestedStart += 2;
                }
                if ((flags & 0x40) != 0) {
                    int urlLength = readUnsignedByte(channel, ByteBuffer.allocate(1), nestedStart++);
                    if (urlLength < 0) {
                        return null;
                    }
                    nestedStart += urlLength;
                }
                if ((flags & 0x20) != 0) {
                    nestedStart += 2;
                }
                if (nestedStart > descriptor.end()) {
                    return null;
                }
                Integer objectType = parseDescriptors(channel, nestedStart, descriptor.end(), depth + 1);
                if (objectType != null) {
                    return objectType;
                }
            }
            pos = descriptor.end();
        }
        return null;
    }

    private static Descriptor readDescriptor(FileChannel channel, long start, long end) throws IOException {
        int length = 0;
        int bytes = 0;
        int current;
        do {
            if (start + bytes >= end || bytes == 4) {
                return null;
            }
            current = readUnsignedByte(channel, ByteBuffer.allocate(1), start + bytes++);
            if (current < 0 || length > (Integer.MAX_VALUE >>> 7)) {
                return null;
            }
            length = (length << 7) | (current & 0x7F);
        } while ((current & 0x80) != 0);
        long dataStart = start + bytes;
        long descriptorEnd = dataStart + length;
        return descriptorEnd <= end ? new Descriptor(dataStart, descriptorEnd) : null;
    }

    private static void parseSampleTiming(FileChannel channel, long start, long end, Mp4Track track)
            throws IOException {
        if (start + 8 > end || track.timescale == null) {
            return;
        }
        long entryCount = readUnsignedInt(channel, start + 4, end);
        long pos = start + 8;
        double samples = 0;
        double duration = 0;
        for (long index = 0; index < entryCount && index < MAX_MP4_BOXES && pos + 8 <= end; index++) {
            long sampleCount = readUnsignedInt(channel, pos, end);
            long sampleDelta = readUnsignedInt(channel, pos + 4, end);
            samples += sampleCount;
            duration += (double) sampleCount * sampleDelta;
            if (sampleCount > 0) {
                if (sampleDelta == 0) {
                    track.minFrameRate = -1.0;
                    track.maxFrameRate = -1.0;
                } else {
                    double frameRate = (double) track.timescale / sampleDelta;
                    track.minFrameRate = track.minFrameRate == null
                            ? frameRate
                            : Math.min(track.minFrameRate, frameRate);
                    track.maxFrameRate = track.maxFrameRate == null
                            ? frameRate
                            : Math.max(track.maxFrameRate, frameRate);
                }
            }
            pos += 8;
        }
        if (samples > 0 && duration > 0) {
            track.frameRate = samples * track.timescale / duration;
        }
    }

    private static long readUnsignedInt(FileChannel channel, long pos, long end) throws IOException {
        if (pos + 4 > end) {
            return 0;
        }
        ByteBuffer buffer = ByteBuffer.allocate(4);
        readFullyAt(channel, buffer, pos);
        buffer.flip();
        return Integer.toUnsignedLong(buffer.getInt());
    }

    private static String readType(FileChannel channel, long pos) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        readFullyAt(channel, buffer, pos);
        buffer.flip();
        byte[] type = new byte[4];
        buffer.get(type);
        return new String(type, StandardCharsets.US_ASCII);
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

    private record Descriptor(long dataStart, long end) {
    }

    private record AudioMetadata(String codec, Integer sampleRate, Integer channels) {
    }

    private static final class Mp4Track {
        String handler;
        String videoCodec;
        String audioCodec;
        Long timescale;
        Double frameRate;
        Double minFrameRate;
        Double maxFrameRate;
        Integer audioSampleRate;
        Integer audioChannels;

        void addVideoCodec(String codec) {
            videoCodec = mergeCodec(videoCodec, codec);
        }

        void addAudioMetadata(AudioMetadata metadata) {
            audioCodec = mergeCodec(audioCodec, metadata.codec());
            audioSampleRate = mergeAudioValue(audioSampleRate, metadata.sampleRate());
            audioChannels = mergeAudioValue(audioChannels, metadata.channels());
        }

        private static String mergeCodec(String current, String next) {
            return current == null || current.equals(next) ? next : "UNSUPPORTED";
        }

        private static Integer mergeAudioValue(Integer current, Integer next) {
            if (current == null) {
                return next;
            }
            return next == null || !current.equals(next) ? -1 : current;
        }
    }

    private static final class Mp4Metadata {
        Integer width;
        Integer height;
        Long durationMs;
        String videoCodec;
        String audioCodec;
        Double frameRate;
        Double minFrameRate;
        Double maxFrameRate;
        Integer audioSampleRate;
        Integer audioChannels;

        void addTrack(Mp4Track track) {
            if ("vide".equals(track.handler)) {
                videoCodec = mergeCodec(videoCodec, track.videoCodec == null ? "UNSUPPORTED" : track.videoCodec);
                double trackFrameRate = track.frameRate == null ? -1.0 : track.frameRate;
                double trackMinFrameRate = track.minFrameRate == null ? -1.0 : track.minFrameRate;
                double trackMaxFrameRate = track.maxFrameRate == null ? -1.0 : track.maxFrameRate;
                if (frameRate == null || frameRate == trackFrameRate) {
                    frameRate = trackFrameRate;
                } else {
                    frameRate = -1.0;
                }
                minFrameRate = minFrameRate == null ? trackMinFrameRate : Math.min(minFrameRate, trackMinFrameRate);
                maxFrameRate = maxFrameRate == null ? trackMaxFrameRate : Math.max(maxFrameRate, trackMaxFrameRate);
            } else if ("soun".equals(track.handler)) {
                audioCodec = mergeCodec(audioCodec, track.audioCodec == null ? "UNSUPPORTED" : track.audioCodec);
                audioSampleRate = mergeAudioValue(audioSampleRate, track.audioSampleRate);
                audioChannels = mergeAudioValue(audioChannels, track.audioChannels);
            }
        }

        private static String mergeCodec(String current, String next) {
            return current == null || current.equals(next) ? next : "UNSUPPORTED";
        }

        private static Integer mergeAudioValue(Integer current, Integer next) {
            if (current == null) {
                return next;
            }
            return next == null || !current.equals(next) ? -1 : current;
        }
    }
}
