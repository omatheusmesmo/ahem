package dev.omatheusmesmo.ahem.adapter.out.media;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.DiskSpace;

@ApplicationScoped
public class FileStoreDiskSpace implements DiskSpace {

    @Override
    public long usableBytes(Path directory) {
        try {
            return Files.getFileStore(existing(directory)).getUsableSpace();
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read the free space of the media volume", failure);
        }
    }

    @Override
    public long totalBytes(Path directory) {
        try {
            return Files.getFileStore(existing(directory)).getTotalSpace();
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read the size of the media volume", failure);
        }
    }

    private static Path existing(Path directory) {
        Path candidate = directory.toAbsolutePath();
        while (candidate.getParent() != null && !Files.exists(candidate)) {
            candidate = candidate.getParent();
        }
        return candidate;
    }
}
