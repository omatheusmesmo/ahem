package dev.omatheusmesmo.ahem.adapter.out.media;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.media.StoredMedia;
import dev.omatheusmesmo.ahem.application.port.MediaStore;

@ApplicationScoped
public class FilesystemMediaStore implements MediaStore {

    private static final int BUFFER_SIZE = 8192;
    private static final String TMP_DIR = ".tmp";

    private final Path root;
    private final DiskReserve reserve;

    @Inject
    public FilesystemMediaStore(MediaConfig config, DiskReserve reserve) {
        this(Path.of(config.root()), reserve);
    }

    public FilesystemMediaStore(Path root) {
        this(root, DiskReserve.disabled());
    }

    public FilesystemMediaStore(Path root, DiskReserve reserve) {
        this.root = root.toAbsolutePath().normalize();
        this.reserve = reserve;
    }

    @Override
    public StoredMedia store(UUID ownerId, InputStream content) {
        try (DiskReserve.Claim claim = reserve.claim(root, content.available())) {
            return store(ownerId, content, claim);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to read the media to store", failure);
        }
    }

    @Override
    public StoredMedia store(UUID ownerId, InputStream content, DiskReserve.Claim claim) {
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
                        claim.ensure(read);
                        out.write(buffer, 0, read);
                        claim.written(read);
                        digest.update(buffer, 0, read);
                        sizeBytes += read;
                    }
                }
            }
            String hash = HexFormat.of().formatHex(digest.digest());
            String storagePath = MediaStore.ownerPath(ownerId, hash);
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
    public boolean copyVerified(String source, String target, String sha256) {
        Path destination = root.resolve(target).normalize();
        if (!destination.startsWith(root)) {
            return false;
        }
        try {
            if (!Files.isRegularFile(destination) || !sha256.equals(hashOf(destination))) {
                Optional<Path> original = resolve(source);
                if (original.isEmpty() || !copyThroughTemporaryFile(original.get(), destination, sha256)) {
                    return false;
                }
            }
            for (Path sidecar : sidecarsOf(root.resolve(source).normalize())) {
                String suffix = sidecar.getFileName().toString().substring(sha256.length());
                Path copy = destination.resolveSibling(destination.getFileName() + suffix);
                if (!Files.isRegularFile(copy) || Files.mismatch(sidecar, copy) != -1) {
                    copyThroughTemporaryFile(sidecar, copy, hashOf(sidecar));
                }
            }
            return true;
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to copy stored media file", failure);
        }
    }

    @Override
    public boolean sameContent(String storagePath, String otherStoragePath) {
        Optional<Path> one = resolve(storagePath);
        Optional<Path> other = resolve(otherStoragePath);
        try {
            return one.isPresent() && other.isPresent() && Files.mismatch(one.get(), other.get()) == -1;
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to compare stored media files", failure);
        }
    }

    @Override
    public List<String> filesOutsideOwnerDirectories() {
        List<String> found = new ArrayList<>();
        for (Path first : hexDirectories(root)) {
            for (Path second : hexDirectories(first)) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(second, Files::isRegularFile)) {
                    files.forEach(file -> found.add(first.getFileName() + "/" + second.getFileName() + "/"
                            + file.getFileName()));
                } catch (IOException failure) {
                    throw new UncheckedIOException("Failed to list stored media files", failure);
                }
            }
        }
        return found;
    }

    private static List<Path> hexDirectories(Path parent) {
        if (!Files.isDirectory(parent)) {
            return List.of();
        }
        try (DirectoryStream<Path> children = Files.newDirectoryStream(parent,
                child -> Files.isDirectory(child) && isHexPair(child.getFileName().toString()))) {
            List<Path> directories = new ArrayList<>();
            children.forEach(directories::add);
            return directories;
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to list stored media files", failure);
        }
    }

    private static boolean isHexPair(String name) {
        return name.length() == 2 && Character.digit(name.charAt(0), 16) >= 0
                && Character.digit(name.charAt(1), 16) >= 0;
    }

    private static List<Path> sidecarsOf(Path original) throws IOException {
        Path directory = original.getParent();
        if (directory == null || !Files.isDirectory(directory)) {
            return List.of();
        }
        String prefix = original.getFileName() + ".";
        try (DirectoryStream<Path> siblings = Files.newDirectoryStream(directory,
                sibling -> sibling.getFileName().toString().startsWith(prefix) && Files.isRegularFile(sibling))) {
            List<Path> sidecars = new ArrayList<>();
            siblings.forEach(sidecars::add);
            return sidecars;
        }
    }

    private boolean copyThroughTemporaryFile(Path source, Path destination, String sha256) throws IOException {
        Path tmpDir = root.resolve(TMP_DIR);
        Files.createDirectories(tmpDir);
        Path tempFile = tmpDir.resolve(UUID.randomUUID() + ".part");
        try {
            Files.copy(source, tempFile);
            try (FileChannel channel = FileChannel.open(tempFile, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            if (!sha256.equals(hashOf(tempFile))) {
                return false;
            }
            Files.createDirectories(destination.getParent());
            try {
                Files.move(tempFile, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tempFile, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    private static String hashOf(Path file) throws IOException {
        MessageDigest digest = sha256();
        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream content = Files.newInputStream(file)) {
            int read;
            while ((read = content.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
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

    @Override
    public void deleteOwnerDirectory(UUID ownerId) {
        Path directory = root.resolve(ownerId.toString());
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path visited, IOException failure) throws IOException {
                    if (failure != null) {
                        throw failure;
                    }
                    Files.delete(visited);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to delete the media directory of a user", failure);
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
