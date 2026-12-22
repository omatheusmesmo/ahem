package dev.omatheusmesmo.ahem.adapter.out.media;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

import jakarta.inject.Singleton;

import dev.omatheusmesmo.ahem.application.port.SlideDocumentWriter;
import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * Writes a PDF with one page per JPEG slide, copying each file unchanged as a {@code DCTDecode} image.
 * Nothing is decoded: memory use is one copy buffer plus a few numbers per slide, whatever the size of
 * the images. The output carries no date or identifier, so the same slides give the same bytes.
 */
@Singleton
public final class JpegSlidePdfWriter implements SlideDocumentWriter {

    static final int BUFFER_BYTES = 64 * 1024;

    private static final int MAX_PAGE_UNITS = 14_400;
    private static final int CATALOG = 1;
    private static final int PAGE_TREE = 2;
    private static final int FIRST_SLIDE_OBJECT = 3;
    private static final int OBJECTS_PER_SLIDE = 3;
    private static final byte[] BINARY_COMMENT = {
            '%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'
    };

    @Override
    public void check(Path jpeg, int slide) throws IOException {
        JpegHeader.read(jpeg, slide);
    }

    /**
     * Writes the document and flushes, but does not close, the output. Every slide is checked before
     * the first byte is written.
     *
     * @return the number of bytes written
     * @throws DomainException when there is no slide or a slide cannot be embedded unchanged
     */
    @Override
    public long write(List<Path> slides, OutputStream output) throws IOException {
        if (slides.isEmpty()) {
            throw new DomainException("A document needs at least one slide");
        }
        List<JpegHeader> headers = new ArrayList<>(slides.size());
        for (int index = 0; index < slides.size(); index++) {
            headers.add(JpegHeader.read(slides.get(index), index + 1));
        }

        Document document = new Document(output, FIRST_SLIDE_OBJECT + slides.size() * OBJECTS_PER_SLIDE);
        document.text("%PDF-1.7\n");
        document.bytes(BINARY_COMMENT, BINARY_COMMENT.length);
        writeCatalogAndPageTree(document, slides.size());
        byte[] buffer = new byte[BUFFER_BYTES];
        for (int index = 0; index < slides.size(); index++) {
            writeSlide(document, index, slides.get(index), headers.get(index), buffer);
        }
        document.finish();
        output.flush();
        return document.position;
    }

    private static void writeCatalogAndPageTree(Document document, int slides) throws IOException {
        document.object(CATALOG, "<< /Type /Catalog /Pages " + PAGE_TREE + " 0 R >>");
        StringJoiner kids = new StringJoiner(" ", "[", "]");
        for (int index = 0; index < slides; index++) {
            kids.add(pageObject(index) + " 0 R");
        }
        document.object(PAGE_TREE, "<< /Type /Pages /Count " + slides + " /Kids " + kids + " >>");
    }

    private static int pageObject(int slide) {
        return FIRST_SLIDE_OBJECT + slide * OBJECTS_PER_SLIDE;
    }

    private static void writeSlide(Document document, int index, Path slide, JpegHeader header, byte[] buffer)
            throws IOException {
        int page = pageObject(index);
        int image = page + 1;
        int content = page + 2;
        String width = pageLength(header.width(), header);
        String height = pageLength(header.height(), header);

        document.object(page, "<< /Type /Page /Parent " + PAGE_TREE + " 0 R /MediaBox [0 0 " + width + " " + height
                + "] /Resources << /XObject << /Im0 " + image + " 0 R >> >> /Contents " + content + " 0 R >>");
        writeImage(document, image, slide, header, buffer);

        String draw = "q " + width + " 0 0 " + height + " 0 0 cm /Im0 Do Q";
        document.object(content, "<< /Length " + draw.length() + " >>\nstream\n" + draw + "\nendstream");
    }

    private static void writeImage(Document document, int number, Path slide, JpegHeader header, byte[] buffer)
            throws IOException {
        String colorSpace = header.components() == 1 ? "/DeviceGray" : "/DeviceRGB";
        try (FileChannel channel = FileChannel.open(slide, StandardOpenOption.READ)) {
            long length = channel.size();
            document.beginObject(number);
            document.text("<< /Type /XObject /Subtype /Image /Width " + header.width() + " /Height "
                    + header.height() + " /ColorSpace " + colorSpace
                    + " /BitsPerComponent 8 /Filter /DCTDecode /Length " + length + " >>\nstream\n");
            ByteBuffer chunk = ByteBuffer.wrap(buffer);
            long remaining = length;
            while (remaining > 0) {
                chunk.clear().limit((int) Math.min(buffer.length, remaining));
                int read = channel.read(chunk);
                if (read < 0) {
                    throw new IOException("A slide became shorter while it was copied");
                }
                document.bytes(buffer, read);
                remaining -= read;
            }
            document.text("\nendstream\nendobj\n");
        }
    }

    /**
     * One unit per pixel, scaled down proportionally when the longer side would pass the largest page
     * that Acrobat supports.
     */
    private static String pageLength(int pixels, JpegHeader header) {
        int longer = Math.max(header.width(), header.height());
        if (longer <= MAX_PAGE_UNITS) {
            return Integer.toString(pixels);
        }
        return BigDecimal.valueOf((long) pixels * MAX_PAGE_UNITS)
                .divide(BigDecimal.valueOf(longer), 4, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    private static final class Document {

        private final OutputStream output;
        private final long[] offsets;
        private long position;

        private Document(OutputStream output, int size) {
            this.output = output;
            this.offsets = new long[size];
        }

        private void text(String value) throws IOException {
            byte[] encoded = value.getBytes(StandardCharsets.US_ASCII);
            bytes(encoded, encoded.length);
        }

        private void bytes(byte[] value, int length) throws IOException {
            output.write(value, 0, length);
            position += length;
        }

        private void beginObject(int number) throws IOException {
            offsets[number] = position;
            text(number + " 0 obj\n");
        }

        private void object(int number, String body) throws IOException {
            beginObject(number);
            text(body + "\nendobj\n");
        }

        private void finish() throws IOException {
            long crossReference = position;
            text("xref\n0 " + offsets.length + "\n0000000000 65535 f \n");
            for (int number = 1; number < offsets.length; number++) {
                text(String.format(Locale.ROOT, "%010d 00000 n \n", offsets[number]));
            }
            text("trailer\n<< /Size " + offsets.length + " /Root " + CATALOG + " 0 R >>\nstartxref\n"
                    + crossReference + "\n%%EOF\n");
        }
    }
}
