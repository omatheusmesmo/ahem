package dev.omatheusmesmo.ahem.adapter.out.media;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * What has to be known about a JPEG before its bytes can be embedded unchanged in a PDF. Only the
 * marker segments up to the frame header are read, never the image data.
 */
record JpegHeader(int width, int height, int components) {

    private static final int MAX_MARKERS = 10_000;
    private static final int START_OF_IMAGE = 0xFFD8;
    private static final int APP1 = 0xE1;
    private static final int EXIF_ORIENTATION_TAG = 0x0112;
    private static final int TIFF_START = 6;
    private static final int IFD_ENTRY_BYTES = 12;

    static JpegHeader read(Path file, int slide) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            if (channel.size() < 2 || unsignedShort(channel, 0, slide) != START_OF_IMAGE) {
                throw refuse(slide, "is not a JPEG image");
            }
            return scan(channel, slide);
        }
    }

    private static JpegHeader scan(FileChannel channel, int slide) throws IOException {
        long position = 2;
        for (int markers = 0; markers < MAX_MARKERS; markers++) {
            if (unsignedByte(channel, position++, slide) != 0xFF) {
                continue;
            }
            int marker = unsignedByte(channel, position++, slide);
            while (marker == 0xFF) {
                marker = unsignedByte(channel, position++, slide);
            }
            if (marker == 0x00 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD8)) {
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) {
                break;
            }
            int length = unsignedShort(channel, position, slide);
            if (length < 2) {
                break;
            }
            if (isStartOfFrame(marker)) {
                return frame(channel, position, marker, length, slide);
            }
            if (marker == APP1) {
                requireUpright(read(channel, position + 2, length - 2, slide), slide);
            }
            position += length;
        }
        throw refuse(slide, "has no readable JPEG frame header");
    }

    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    private static JpegHeader frame(FileChannel channel, long position, int marker, int length, int slide)
            throws IOException {
        if (marker > 0xC2) {
            throw refuse(slide, "is not a baseline, extended or progressive JPEG");
        }
        ByteBuffer segment = read(channel, position + 2, 6, slide);
        int precision = segment.get() & 0xFF;
        int height = segment.getShort() & 0xFFFF;
        int width = segment.getShort() & 0xFFFF;
        int components = segment.get() & 0xFF;
        if (precision != 8) {
            throw refuse(slide, "has " + precision + " bits per component, only 8 can be embedded");
        }
        if (width == 0 || height == 0 || length != 8 + 3 * components) {
            throw refuse(slide, "has an invalid JPEG frame header");
        }
        if (components == 4) {
            throw refuse(slide, "is a CMYK or YCCK JPEG, export it as RGB or greyscale");
        }
        if (components != 1 && components != 3) {
            throw refuse(slide, "has " + components + " colour components, only 1 or 3 can be embedded");
        }
        return new JpegHeader(width, height, components);
    }

    /**
     * PDF viewers ignore the EXIF orientation of an embedded JPEG, so a rotated slide would come out
     * sideways. A malformed EXIF block is ignored, as image viewers do.
     */
    private static void requireUpright(ByteBuffer exif, int slide) {
        if (exif.limit() < TIFF_START + 8
                || !"Exif\0\0".equals(new String(exif.array(), 0, TIFF_START, StandardCharsets.US_ASCII))) {
            return;
        }
        ByteBuffer tiff = exif.position(TIFF_START).slice();
        int byteOrder = tiff.getShort(0) & 0xFFFF;
        if (byteOrder == 0x4949) {
            tiff.order(ByteOrder.LITTLE_ENDIAN);
        } else if (byteOrder != 0x4D4D) {
            return;
        }
        long directory = Integer.toUnsignedLong(tiff.getInt(4));
        if (directory + 2 > tiff.limit()) {
            return;
        }
        int entries = tiff.getShort((int) directory) & 0xFFFF;
        for (int entry = 0; entry < entries; entry++) {
            long offset = directory + 2 + (long) entry * IFD_ENTRY_BYTES;
            if (offset + IFD_ENTRY_BYTES > tiff.limit()) {
                return;
            }
            if ((tiff.getShort((int) offset) & 0xFFFF) == EXIF_ORIENTATION_TAG) {
                int orientation = tiff.getShort((int) offset + 8) & 0xFFFF;
                if (orientation >= 2 && orientation <= 8) {
                    throw refuse(slide, "is rotated or mirrored by its EXIF orientation, export it upright");
                }
                return;
            }
        }
    }

    private static int unsignedByte(FileChannel channel, long position, int slide) throws IOException {
        return read(channel, position, 1, slide).get() & 0xFF;
    }

    private static int unsignedShort(FileChannel channel, long position, int slide) throws IOException {
        return read(channel, position, 2, slide).getShort() & 0xFFFF;
    }

    private static ByteBuffer read(FileChannel channel, long position, int count, int slide) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(count);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, position + buffer.position()) < 0) {
                throw refuse(slide, "is a truncated JPEG");
            }
        }
        return buffer.flip();
    }

    private static DomainException refuse(int slide, String reason) {
        return new DomainException("Slide " + slide + " " + reason);
    }
}
