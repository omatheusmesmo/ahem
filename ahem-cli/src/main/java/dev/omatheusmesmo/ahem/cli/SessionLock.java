package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.util.concurrent.locks.Lock;

/**
 * Exclusive hold on the stored session, against other processes through a file lock and against other threads of this
 * one through {@code threads}: a file lock belongs to the whole process.
 */
final class SessionLock {

    /** What runs while the session is held. */
    @FunctionalInterface
    interface Action<T> {

        T run() throws CliException;
    }

    private SessionLock() {
    }

    /**
     * Runs {@code action} once no other thread and no other process holds the session, and lets go when it ends,
     * however it ends.
     */
    static <T> T holding(Lock threads, Path file, Action<T> action) throws IOException, CliException {
        threads.lock();
        try (FileChannel channel = OwnerOnlyFiles.openForLocking(file); FileLock held = channel.lock()) {
            return action.run();
        } finally {
            threads.unlock();
        }
    }
}
