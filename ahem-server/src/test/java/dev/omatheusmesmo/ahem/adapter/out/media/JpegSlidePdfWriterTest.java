package dev.omatheusmesmo.ahem.adapter.out.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.domain.DomainException;

class JpegSlidePdfWriterTest {

    private final JpegSlidePdfWriter writer = new JpegSlidePdfWriter();

    @TempDir
    Path tempDir;

    @Test
    void writesOnePagePerSlideWithTheJpegBytesUntouched() throws IOException {
        Path baseline = jpeg("baseline.jpg", 1080, 1350, BufferedImage.TYPE_INT_RGB, false);
        Path progressive = jpeg("progressive.jpg", 1080, 1080, BufferedImage.TYPE_INT_RGB, true);
        Path grey = jpeg("grey.jpg", 1200, 628, BufferedImage.TYPE_BYTE_GRAY, false);
        assertTrue(containsMarker(progressive, 0xC2));
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        long written = writer.write(List.of(baseline, progressive, grey), output);

        byte[] pdf = output.toByteArray();
        assertEquals(pdf.length, written);
        ParsedPdf parsed = ParsedPdf.parse(pdf);
        assertEquals(3, parsed.pages().size());
        parsed.assertPage(0, baseline, 1080, 1350, "/DeviceRGB", "1080 1350");
        parsed.assertPage(1, progressive, 1080, 1080, "/DeviceRGB", "1080 1080");
        parsed.assertPage(2, grey, 1200, 628, "/DeviceGray", "1200 628");
    }

    @Test
    void writesTheSameBytesForTheSameSlides() throws IOException {
        Path slide = jpeg("slide.jpg", 108, 135, BufferedImage.TYPE_INT_RGB, false);
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        ByteArrayOutputStream second = new ByteArrayOutputStream();

        writer.write(List.of(slide, slide), first);
        writer.write(List.of(slide, slide), second);

        assertArrayEquals(first.toByteArray(), second.toByteArray());
    }

    @Test
    void scalesPagesLargerThanTheViewerLimitAndKeepsTheirProportions() throws IOException {
        Path wide = file("wide.jpg", header(0xC0, 8, 28_800, 14_400, 3));
        Path tall = file("tall.jpg", header(0xC0, 8, 1_000, 30_000, 3));
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.write(List.of(wide, tall), output);

        ParsedPdf parsed = ParsedPdf.parse(output.toByteArray());
        parsed.assertPage(0, wide, 28_800, 14_400, "/DeviceRGB", "14400 7200");
        parsed.assertPage(1, tall, 1_000, 30_000, "/DeviceRGB", "480 14400");
    }

    @Test
    void copiesALargeSlideInBoundedChunks() throws IOException {
        byte[] large = Arrays.copyOf(header(0xC0, 8, 1080, 1350, 3), 1024 * 1024);
        Path slide = file("large.jpg", large);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        List<Integer> chunks = new ArrayList<>();
        OutputStream recording = new FilterOutputStream(bytes) {
            @Override
            public void write(byte[] value, int offset, int length) throws IOException {
                chunks.add(length);
                out.write(value, offset, length);
            }
        };

        writer.write(List.of(slide), recording);

        assertTrue(chunks.stream().allMatch(length -> length <= JpegSlidePdfWriter.BUFFER_BYTES));
        ParsedPdf.parse(bytes.toByteArray()).assertPage(0, slide, 1080, 1350, "/DeviceRGB", "1080 1350");
    }

    @Test
    void acceptsAnUprightExifOrientation() throws IOException {
        Path slide = file("upright.jpg", withExif(header(0xC0, 8, 40, 30, 3), ByteOrder.BIG_ENDIAN, 1));
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writer.write(List.of(slide), output);

        ParsedPdf.parse(output.toByteArray()).assertPage(0, slide, 40, 30, "/DeviceRGB", "40 30");
    }

    @Test
    void refusesWhatItCannotEmbedBeforeWritingAnything() throws IOException {
        byte[] rgb = header(0xC0, 8, 40, 30, 3);
        assertRefused(header(0xC0, 8, 40, 30, 4), "CMYK");
        assertRefused(header(0xC0, 8, 40, 30, 2), "2 colour components");
        assertRefused(header(0xC1, 12, 40, 30, 3), "12 bits per component");
        assertRefused(header(0xC3, 8, 40, 30, 3), "not a baseline");
        assertRefused(header(0xC9, 8, 40, 30, 3), "not a baseline");
        assertRefused(header(0xC0, 8, 40, 0, 3), "invalid JPEG frame header");
        assertRefused(withExif(rgb, ByteOrder.BIG_ENDIAN, 6), "EXIF orientation");
        assertRefused(withExif(rgb, ByteOrder.LITTLE_ENDIAN, 3), "EXIF orientation");
        assertRefused(Arrays.copyOf(rgb, 8), "truncated");
        assertRefused(new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9 }, "no readable JPEG frame");
        assertRefused("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), "not a JPEG");
    }

    @Test
    void refusesADocumentWithoutSlides() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        assertThrows(DomainException.class, () -> writer.write(List.of(), output));

        assertEquals(0, output.size());
    }

    private void assertRefused(byte[] second, String reason) throws IOException {
        Path good = file("good.jpg", header(0xC0, 8, 40, 30, 3));
        Path bad = file("bad.jpg", second);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        DomainException refusal = assertThrows(DomainException.class,
                () -> writer.write(List.of(good, bad), output));

        assertTrue(refusal.getMessage().startsWith("Slide 2 "), refusal.getMessage());
        assertTrue(refusal.getMessage().contains(reason), refusal.getMessage());
        assertEquals(0, output.size());
    }

    private Path file(String name, byte[] content) throws IOException {
        return Files.write(tempDir.resolve(name), content);
    }

    private Path jpeg(String name, int width, int height, int type, boolean progressive) throws IOException {
        Path target = tempDir.resolve(name);
        BufferedImage image = new BufferedImage(width, height, type);
        ImageWriter jpegWriter = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(target.toFile())) {
            jpegWriter.setOutput(output);
            ImageWriteParam parameters = jpegWriter.getDefaultWriteParam();
            if (progressive) {
                parameters.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            }
            jpegWriter.write(null, new IIOImage(image, null, null), parameters);
        } finally {
            jpegWriter.dispose();
            image.flush();
        }
        return target;
    }

    private static boolean containsMarker(Path jpeg, int marker) throws IOException {
        byte[] bytes = Files.readAllBytes(jpeg);
        for (int index = 0; index < bytes.length - 1; index++) {
            if ((bytes[index] & 0xFF) == 0xFF && (bytes[index + 1] & 0xFF) == marker) {
                return true;
            }
        }
        return false;
    }

    private static byte[] header(int frameMarker, int precision, int width, int height, int components) {
        ByteBuffer buffer = ByteBuffer.allocate(14 + 3 * components);
        buffer.put((byte) 0xFF).put((byte) 0xD8);
        buffer.put((byte) 0xFF).put((byte) frameMarker).putShort((short) (8 + 3 * components));
        buffer.put((byte) precision).putShort((short) height).putShort((short) width).put((byte) components);
        buffer.position(buffer.position() + 3 * components);
        buffer.put((byte) 0xFF).put((byte) 0xD9);
        return buffer.array();
    }

    private static byte[] withExif(byte[] jpeg, ByteOrder order, int orientation) {
        ByteBuffer tiff = ByteBuffer.allocate(26).order(order);
        tiff.put((byte) (order == ByteOrder.BIG_ENDIAN ? 'M' : 'I'));
        tiff.put((byte) (order == ByteOrder.BIG_ENDIAN ? 'M' : 'I'));
        tiff.putShort((short) 42).putInt(8);
        tiff.putShort((short) 1);
        tiff.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation);
        ByteBuffer result = ByteBuffer.allocate(jpeg.length + 4 + 6 + tiff.capacity());
        result.put(jpeg, 0, 2);
        result.put((byte) 0xFF).put((byte) 0xE1).putShort((short) (2 + 6 + tiff.capacity()));
        result.put("Exif\0\0".getBytes(StandardCharsets.US_ASCII)).put(tiff.array());
        result.put(jpeg, 2, jpeg.length - 2);
        return result.array();
    }

    private record ParsedPdf(byte[] bytes, String text, List<Integer> offsets, List<Integer> pages) {

        static ParsedPdf parse(byte[] bytes) {
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            assertTrue(text.startsWith("%PDF-1.7\n"));
            Matcher end = Pattern.compile("startxref\n(\\d+)\n%%EOF\n$").matcher(text);
            assertTrue(end.find());
            int crossReference = Integer.parseInt(end.group(1));
            Matcher table = Pattern.compile("xref\n0 (\\d+)\n0000000000 65535 f \n").matcher(text);
            assertTrue(table.find(crossReference));
            assertEquals(crossReference, table.start());
            int size = Integer.parseInt(table.group(1));
            List<Integer> offsets = new ArrayList<>(List.of(0));
            for (int number = 1; number < size; number++) {
                int start = table.end() + (number - 1) * 20;
                String entry = text.substring(start, start + 20);
                assertTrue(entry.matches("\\d{10} 00000 n \n"), entry);
                int offset = Integer.parseInt(entry.substring(0, 10));
                assertTrue(text.startsWith(number + " 0 obj\n", offset), "object " + number);
                offsets.add(offset);
            }
            assertTrue(text.startsWith("trailer\n<< /Size " + size + " /Root 1 0 R >>\n",
                    table.end() + (size - 1) * 20));
            assertTrue(object(text, offsets, 1).contains("/Type /Catalog /Pages 2 0 R"));
            String tree = object(text, offsets, 2);
            Matcher kids = Pattern.compile("/Count (\\d+) /Kids \\[([^\\]]*)]").matcher(tree);
            assertTrue(kids.find());
            List<Integer> pages = new ArrayList<>();
            Matcher reference = Pattern.compile("\\b(\\d++) 0 R").matcher(kids.group(2));
            while (reference.find()) {
                pages.add(Integer.parseInt(reference.group(1)));
            }
            assertEquals(Integer.parseInt(kids.group(1)), pages.size());
            return new ParsedPdf(bytes, text, offsets, pages);
        }

        void assertPage(int index, Path source, int width, int height, String colorSpace, String pageSize)
                throws IOException {
            String page = object(text, offsets, pages.get(index));
            assertTrue(page.contains("/Type /Page /Parent 2 0 R /MediaBox [0 0 " + pageSize + "]"), page);

            int image = reference(page, "/Im0 ");
            byte[] jpeg = Files.readAllBytes(source);
            String dictionary = object(text, offsets, image);
            assertTrue(dictionary.startsWith(image + " 0 obj\n<< /Type /XObject /Subtype /Image /Width " + width
                    + " /Height " + height + " /ColorSpace " + colorSpace
                    + " /BitsPerComponent 8 /Filter /DCTDecode /Length " + jpeg.length + " >>\nstream\n"));
            int start = text.indexOf("stream\n", offsets.get(image)) + "stream\n".length();
            assertArrayEquals(jpeg, Arrays.copyOfRange(bytes, start, start + jpeg.length));
            assertTrue(text.startsWith("\nendstream\nendobj\n", start + jpeg.length));

            String size = pageSize.replace(" ", " 0 0 ");
            String draw = "q " + size + " 0 0 cm /Im0 Do Q";
            assertTrue(object(text, offsets, reference(page, "/Contents "))
                    .contains("<< /Length " + draw.length() + " >>\nstream\n" + draw + "\nendstream"));
        }

        private static int reference(String object, String key) {
            Matcher matcher = Pattern.compile(Pattern.quote(key) + "(\\d+) 0 R").matcher(object);
            assertTrue(matcher.find(), object);
            return Integer.parseInt(matcher.group(1));
        }

        private static String object(String text, List<Integer> offsets, int number) {
            int start = offsets.get(number);
            return text.substring(start, text.indexOf("endobj\n", start));
        }
    }
}
