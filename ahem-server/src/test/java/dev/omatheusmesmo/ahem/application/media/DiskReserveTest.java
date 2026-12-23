package dev.omatheusmesmo.ahem.application.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.adapter.out.media.FilesystemMediaStore;

class DiskReserveTest {

    private static final long RESERVE = 1_000_000;
    private static final int FILE = 300_000;

    @TempDir
    Path root;

    @Test
    void refusesAKnownSizeBeforeWriting() throws Exception {
        FilesystemMediaStore store = store(RESERVE + FILE - 1);

        assertThrows(InsufficientStorageException.class,
                () -> store.store(UUID.randomUUID(), new ByteArrayInputStream(new byte[FILE])));

        assertEquals(0, filesOnDisk());
    }

    @Test
    void refusesAnUnknownSizeWhileStreamingAndLeavesNoPartialFile() throws Exception {
        FilesystemMediaStore store = store(RESERVE + FILE - 1);

        assertThrows(InsufficientStorageException.class,
                () -> store.store(UUID.randomUUID(), unknownSize(new byte[FILE])));

        assertEquals(0, filesOnDisk());
    }

    @Test
    void parallelWritesCannotPassTheReserveTogether() throws Exception {
        DiskReserve reserve = new DiskReserve(directory -> RESERVE + FILE + FILE / 2 - bytesOnDisk(), RESERVE);
        FilesystemMediaStore store = new FilesystemMediaStore(root, reserve);
        int writers = 8;
        CountDownLatch start = new CountDownLatch(1);
        int stored = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(writers)) {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < writers; i++) {
                byte[] content = new byte[FILE];
                content[0] = (byte) i;
                results.add(pool.submit(() -> {
                    start.await();
                    return store.store(UUID.randomUUID(), unknownSize(content));
                }));
            }
            start.countDown();
            for (Future<?> result : results) {
                try {
                    result.get();
                    stored++;
                } catch (ExecutionException refused) {
                    assertEquals(InsufficientStorageException.class, refused.getCause().getClass());
                }
            }
        }

        assertEquals(stored, filesOnDisk());
        assertTrue(stored <= 1, "stored " + stored);
        assertEquals(0, reserve.claimedBytes());
    }

    @Test
    void aClaimIsReleasedWhenItCloses() {
        DiskReserve reserve = new DiskReserve(directory -> RESERVE + FILE, RESERVE);

        try (DiskReserve.Claim claim = reserve.claim(root, FILE)) {
            assertThrows(InsufficientStorageException.class, () -> reserve.claim(root, 1));
            claim.written(FILE / 2);
            assertEquals(FILE - FILE / 2, reserve.claimedBytes());
        }

        assertEquals(0, reserve.claimedBytes());
    }

    @Test
    void aClosedClaimCannotGrowAgain() {
        DiskReserve reserve = new DiskReserve(directory -> RESERVE + FILE, RESERVE);
        DiskReserve.Claim claim = reserve.claim(root, 0);
        claim.close();

        assertThrows(IllegalStateException.class, () -> claim.ensure(1));

        assertEquals(0, reserve.claimedBytes());
    }

    @Test
    void aReserveOfZeroRefusesNothing() {
        DiskReserve reserve = new DiskReserve(directory -> 0, 0);

        reserve.claim(root, Long.MAX_VALUE / 2).close();

        assertEquals(0, reserve.claimedBytes());
    }

    private FilesystemMediaStore store(long free) {
        return new FilesystemMediaStore(root, new DiskReserve(directory -> free - bytesOnDisk(), RESERVE));
    }

    private static InputStream unknownSize(byte[] content) {
        return new ByteArrayInputStream(content) {
            @Override
            public int available() {
                return 0;
            }
        };
    }

    private long filesOnDisk() {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).count();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * A file that moves from the temporary directory to its final one while the tree is walked can be missed, which
     * a real volume never does. Two walks in a row that agree rule that out.
     */
    private long bytesOnDisk() {
        long previous = walkedBytes();
        long current = walkedBytes();
        while (current != previous) {
            previous = current;
            current = walkedBytes();
        }
        return current;
    }

    private long walkedBytes() {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.mapToLong(path -> path.toFile().isFile() ? path.toFile().length() : 0).sum();
        } catch (IOException | UncheckedIOException vanished) {
            return walkedBytes();
        }
    }
}
