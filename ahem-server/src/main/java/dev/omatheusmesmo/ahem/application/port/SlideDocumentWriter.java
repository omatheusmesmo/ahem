package dev.omatheusmesmo.ahem.application.port;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.List;

import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * Writes a PDF with one page per JPEG slide, without decoding the images. The same slides in the same
 * order always give the same bytes.
 */
public interface SlideDocumentWriter {

    /**
     * Reads only the header of a slide.
     *
     * @param slide its position, counted from 1, used in the refusal
     * @throws DomainException when the slide cannot be a page of a document
     */
    void check(Path jpeg, int slide) throws IOException;

    /**
     * @return the number of bytes written
     * @throws DomainException when there is no slide or a slide is refused by {@link #check}
     */
    long write(List<Path> jpegs, OutputStream output) throws IOException;
}
