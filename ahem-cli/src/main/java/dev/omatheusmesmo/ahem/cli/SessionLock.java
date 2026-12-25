package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.concurrent.locks.Lock;

/**
 * Exclusive hold on the stored session, against other processes through a file lock and against other threads of this
 * one through {@code threads}: a file lock belongs to the whole process.
 */
public final class SessionLock implements AutoCloseable {

    private final Lock threads;
    private final FileChannel channel;

    private SessionLock(Lock threads, FileChannel channel) {
        this.threads = threads;
        this.channel = channel;
    }

    static SessionLock acquire(Lock threads, Path file) throws IOException {
        threads.lock();
        boolean acquired = false;
        FileChannel channel = null;
        try {
            channel = OwnerOnlyFiles.openForLocking(file);
            channel.lock();
            acquired = true;
            return new SessionLock(threads, channel);
        } finally {
            if (!acquired) {
                release(threads, channel);
            }
        }
    }

    @Override
    public void close() throws IOException {
        release(threads, channel);
    }

    private static void release(Lock threads, FileChannel channel) throws IOException {
        try {
            if (channel != null) {
                channel.close();
            }
        } finally {
            threads.unlock();
        }
    }
}
