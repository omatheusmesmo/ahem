package dev.omatheusmesmo.ahem.application.port;

import java.io.IOException;
import java.nio.file.Path;

import dev.omatheusmesmo.ahem.domain.DomainException;

public interface ImageTranscoder {

    /** Scales a PNG wider than Instagram accepts down while decoding it. */
    TranscodedImage transcodePngToJpeg(Path png, Path jpeg) throws IOException;

    /**
     * Keeps every pixel, for images that do not go to Instagram. The caller bounds the pixel count.
     *
     * @throws DomainException when the PNG cannot be decoded
     */
    TranscodedImage transcodePngToJpegAtFullSize(Path png, Path jpeg) throws IOException;

    record TranscodedImage(int width, int height, long sizeBytes) {
    }
}
