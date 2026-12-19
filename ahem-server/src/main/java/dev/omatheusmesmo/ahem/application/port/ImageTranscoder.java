package dev.omatheusmesmo.ahem.application.port;

import java.io.IOException;
import java.nio.file.Path;

public interface ImageTranscoder {

    TranscodedImage transcodePngToJpeg(Path png, Path jpeg) throws IOException;

    record TranscodedImage(int width, int height, long sizeBytes) {
    }
}
