package dev.omatheusmesmo.ahem.application.port;

import java.nio.file.Path;

public interface DiskSpace {

    /** The bytes that can still be written to the volume of the directory, which does not need to exist yet. */
    long usableBytes(Path directory);

    /** The size of the volume of the directory, zero when it is not known. */
    default long totalBytes(Path directory) {
        return 0;
    }
}
