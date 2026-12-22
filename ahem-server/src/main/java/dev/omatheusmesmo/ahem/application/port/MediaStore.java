package dev.omatheusmesmo.ahem.application.port;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.InsufficientStorageException;
import dev.omatheusmesmo.ahem.application.media.StoredMedia;

public interface MediaStore {

    /**
     * Stores the bytes in the directory of the owner: two owners never share a file.
     *
     * @throws InsufficientStorageException when the file would leave less than the free space reserve
     */
    StoredMedia store(UUID ownerId, InputStream content);

    /** Stores the bytes under a claim on the disk reserve that the caller already holds. */
    StoredMedia store(UUID ownerId, InputStream content, DiskReserve.Claim claim);

    /** Where the file with this hash lives for this owner, relative to the media root. */
    static String ownerPath(UUID ownerId, String sha256) {
        return ownerId + "/" + sha256.substring(0, 2) + "/" + sha256.substring(2, 4) + "/" + sha256;
    }

    /**
     * Makes {@code target} a verified copy of {@code source}, together with the variant files written beside it.
     *
     * @return {@code false} when there is no copy with this hash at the target and none can be made
     */
    boolean copyVerified(String source, String target, String sha256);

    /** Whether both files exist with the same bytes. */
    boolean sameContent(String storagePath, String otherStoragePath);

    /** The files of the layout without owner directories. */
    List<String> filesOutsideOwnerDirectories();

    Optional<Path> resolve(String storagePath);

    /**
     * Derived file written beside the original as {@code storagePath + "." + variant} (for example
     * {@code jpeg} from image transcoding). A missing file means the variant is not ready yet.
     */
    Optional<Path> resolveVariant(String storagePath, String variant);

    void delete(String storagePath);

    /** Removes the directory of the owner with everything in it. Links are removed, never followed. */
    void deleteOwnerDirectory(UUID ownerId);
}
