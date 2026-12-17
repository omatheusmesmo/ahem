package dev.omatheusmesmo.ahem.application.port;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

import dev.omatheusmesmo.ahem.application.media.StoredMedia;

public interface MediaStore {

    StoredMedia store(InputStream content);

    Optional<Path> resolve(String storagePath);

    void delete(String storagePath);
}
