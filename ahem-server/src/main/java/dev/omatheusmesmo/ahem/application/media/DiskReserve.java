package dev.omatheusmesmo.ahem.application.media;

import java.nio.file.Path;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.port.DiskSpace;

/**
 * Keeps {@code ahem.media.min-free-space} free on the media volume. A writer claims bytes before it writes them
 * and reports them once they are on disk, so that writers running at the same time cannot pass the reserve
 * together. A reserve of zero turns the check off.
 */
@ApplicationScoped
public class DiskReserve {

    private static final long BLOCK = 1024L * 1024L;

    private final DiskSpace disk;
    private final long minFree;
    private long claimed;

    @Inject
    public DiskReserve(DiskSpace disk, MediaConfig config) {
        this(disk, config.minFreeSpace().asLongValue());
    }

    public DiskReserve(DiskSpace disk, long minFree) {
        this.disk = disk;
        this.minFree = minFree;
    }

    public static DiskReserve disabled() {
        return new DiskReserve(directory -> Long.MAX_VALUE, 0);
    }

    /**
     * @param bytes the bytes that are known to follow, zero when the size is not known
     * @throws InsufficientStorageException when writing them would leave less than the reserve
     */
    public Claim claim(Path directory, long bytes) {
        return claim(directory, bytes, 1);
    }

    /**
     * Claims {@code bytes} for a file that will be on disk {@code copies} times before the writing ends.
     */
    public synchronized Claim claim(Path directory, long bytes, int copies) {
        if (minFree > 0) {
            long available = available(directory);
            if (available < 0 || bytes > available / copies) {
                throw new InsufficientStorageException();
            }
        }
        claimed += bytes;
        return new Claim(directory, bytes);
    }

    /** A claim that is never refused, for the small files that publishing stored media needs. */
    public Claim exempt() {
        return new Claim(null, 0);
    }

    public synchronized long claimedBytes() {
        return claimed;
    }

    private long available(Path directory) {
        return disk.usableBytes(directory) - claimed - minFree;
    }

    private synchronized long grow(Path directory, long missing) {
        long granted = Math.max(missing, BLOCK);
        if (minFree > 0) {
            long available = available(directory);
            if (missing > available) {
                throw new InsufficientStorageException();
            }
            granted = Math.min(granted, available);
        }
        claimed += granted;
        return granted;
    }

    private synchronized void release(long bytes) {
        claimed -= bytes;
    }

    public final class Claim implements AutoCloseable {

        private final Path directory;
        private long remaining;
        private boolean closed;

        private Claim(Path directory, long bytes) {
            this.directory = directory;
            this.remaining = bytes;
        }

        /**
         * Makes sure that this many bytes are claimed before they are written.
         *
         * @throws IllegalStateException when the claim was closed, which stops a writer whose request is over
         */
        public synchronized void ensure(long bytes) {
            if (closed) {
                throw new IllegalStateException("The claim on the disk reserve is closed");
            }
            if (directory != null && bytes > remaining) {
                remaining += grow(directory, bytes - remaining);
            }
        }

        /** Bytes that are on disk now count in the free space, not in the claim. */
        public synchronized void written(long bytes) {
            long landed = Math.min(bytes, remaining);
            remaining -= landed;
            release(landed);
        }

        @Override
        public synchronized void close() {
            release(remaining);
            remaining = 0;
            closed = true;
        }
    }
}
