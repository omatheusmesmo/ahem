package dev.omatheusmesmo.ahem.application.port;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

import dev.omatheusmesmo.ahem.application.media.StoredMedia;

public interface MediaStore {

    StoredMedia store(InputStream content);

    Optional<Path> resolve(String storagePath);

    /**
     * Derived file written beside the original as {@code storagePath + "." + variant} (for example
     * {@code jpeg} from image transcoding). A missing file means the variant is not ready yet.
     */
    Optional<Path> resolveVariant(String storagePath, String variant);

    void delete(String storagePath);
}
