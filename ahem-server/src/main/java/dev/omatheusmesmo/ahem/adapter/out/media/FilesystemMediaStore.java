package dev.omatheusmesmo.ahem.adapter.out.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.media.StoredMedia;
import dev.omatheusmesmo.ahem.application.port.MediaStore;

@ApplicationScoped
public class FilesystemMediaStore implements MediaStore {

    private static final int BUFFER_SIZE = 8192;
    private static final String TMP_DIR = ".tmp";

    private final Path root;

    @Inject
    public FilesystemMediaStore(MediaConfig config) {
        this(Path.of(config.root()));
    }

    public FilesystemMediaStore(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public StoredMedia store(InputStream content) {
        Path tmpDir = root.resolve(TMP_DIR);
        Path tempFile = tmpDir.resolve(UUID.randomUUID() + ".part");
        try {
            Files.createDirectories(tmpDir);
            MessageDigest digest = sha256();
            long sizeBytes = 0;
            byte[] buffer = new byte[BUFFER_SIZE];
            try (OutputStream out = Files.newOutputStream(tempFile)) {
                int read;
                while ((read = content.read(buffer)) >= 0) {
                    if (read > 0) {
                        out.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        sizeBytes += read;
                    }
                }
            }
            String hash = HexFormat.of().formatHex(digest.digest());
            String storagePath = hash.substring(0, 2) + "/" + hash.substring(2, 4) + "/" + hash;
            Path target = root.resolve(storagePath).normalize();
            Files.createDirectories(target.getParent());
            if (!Files.exists(target)) {
                try {
                    Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return new StoredMedia(hash, sizeBytes, storagePath, target);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to write media to storage", failure);
        } finally {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public Optional<Path> resolveVariant(String storagePath, String variant) {
        if (variant == null || !variant.matches("[a-z0-9]{1,32}")) {
            return Optional.empty();
        }
        return resolve(storagePath + "." + variant);
    }

    @Override
    public Optional<Path> resolve(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            return Optional.empty();
        }
        Path candidate = root.resolve(storagePath).normalize();
        if (!candidate.startsWith(root) || !Files.isRegularFile(candidate)) {
            return Optional.empty();
        }
        return Optional.of(candidate);
    }

    @Override
    public void delete(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            return;
        }
        Path candidate = root.resolve(storagePath).normalize();
        if (!candidate.startsWith(root)) {
            return;
        }
        try {
            Files.deleteIfExists(candidate);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to delete stored media file", failure);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }
}
