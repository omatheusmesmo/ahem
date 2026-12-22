package dev.omatheusmesmo.ahem.cli.skill;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.cli.CliException;

/**
 * Writes and removes the skill. A file is replaced or removed only when the marker shows that its
 * current content is what an earlier install wrote, unless the caller forces it.
 */
public final class SkillInstaller {

    private final String version;

    public SkillInstaller(String version) {
        this.version = version;
    }

    public Installation install(SkillTarget target, boolean force) throws CliException {
        Path directory = target.directory();
        try {
            requireInside(target, directory.resolve(SkillMarker.FILE_NAME));
            Optional<SkillMarker> marker = SkillMarker.read(directory);
            Map<String, String> installed = marker.map(SkillMarker::files).orElse(Map.of());

            Map<String, byte[]> changed = new LinkedHashMap<>();
            Map<String, String> hashes = new LinkedHashMap<>();
            List<String> edited = new ArrayList<>();
            boolean present = false;
            for (String name : SkillBundle.FILES) {
                Path file = directory.resolve(name);
                requireInside(target, file);
                byte[] content = SkillBundle.read(name);
                String hash = sha256(content);
                hashes.put(name, hash);
                if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                    changed.put(name, content);
                    continue;
                }
                present = true;
                String current = hashOf(file);
                if (current.equals(hash)) {
                    continue;
                }
                changed.put(name, content);
                if (!current.equals(installed.get(name))) {
                    edited.add(name);
                }
            }

            List<String> obsolete = new ArrayList<>();
            List<String> kept = new ArrayList<>();
            for (Map.Entry<String, String> entry : installed.entrySet()) {
                Path file = directory.resolve(entry.getKey());
                if (SkillBundle.FILES.contains(entry.getKey())) {
                    continue;
                }
                requireInside(target, file);
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                (force || hashOf(file).equals(entry.getValue()) ? obsolete : kept).add(entry.getKey());
            }

            if (!edited.isEmpty() && !force) {
                throw refused("These files in " + directory + " were not written by this command or were edited: "
                        + String.join(", ", edited) + ". Pass --force to overwrite them");
            }

            String previous = marker.map(SkillMarker::version).orElse(null);
            Action action = action(present, previous, changed.isEmpty() && obsolete.isEmpty());
            for (Map.Entry<String, byte[]> entry : changed.entrySet()) {
                write(directory.resolve(entry.getKey()), entry.getValue());
            }
            for (String name : obsolete) {
                Files.delete(directory.resolve(name));
            }
            if (action != Action.UNCHANGED) {
                write(directory.resolve(SkillMarker.FILE_NAME), new SkillMarker(version, hashes).toBytes());
            }
            return new Installation(action, directory, version, previous, List.copyOf(changed.keySet()), edited, kept);
        } catch (IOException failure) {
            throw refused("Cannot write the skill in " + directory + ": " + failure.getClass().getSimpleName());
        }
    }

    public Removal uninstall(SkillTarget target, boolean force) throws CliException {
        Path directory = target.directory();
        try {
            requireInside(target, directory.resolve(SkillMarker.FILE_NAME));
            Optional<SkillMarker> marker = SkillMarker.read(directory);
            if (marker.isEmpty()) {
                return new Removal(directory, false, List.of(), List.of());
            }
            Map<String, String> remaining = new LinkedHashMap<>();
            List<String> removable = new ArrayList<>();
            for (Map.Entry<String, String> entry : marker.get().files().entrySet()) {
                Path file = directory.resolve(entry.getKey());
                requireInside(target, file);
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (force || hashOf(file).equals(entry.getValue())) {
                    removable.add(entry.getKey());
                } else {
                    remaining.put(entry.getKey(), entry.getValue());
                }
            }
            for (String name : removable) {
                Files.delete(directory.resolve(name));
            }
            if (remaining.isEmpty()) {
                Files.delete(directory.resolve(SkillMarker.FILE_NAME));
                deleteIfEmpty(directory.resolve("references"));
                deleteIfEmpty(directory);
            } else {
                write(directory.resolve(SkillMarker.FILE_NAME),
                        new SkillMarker(marker.get().version(), remaining).toBytes());
            }
            return new Removal(directory, true, removable, List.copyOf(remaining.keySet()));
        } catch (IOException failure) {
            throw refused("Cannot remove the skill from " + directory + ": " + failure.getClass().getSimpleName());
        }
    }

    /** Empty when the target holds no skill. The version is null for a copy this command did not write. */
    public Optional<Copy> find(SkillTarget target) throws CliException {
        Path directory = target.directory();
        if (!Files.isRegularFile(directory.resolve(SkillBundle.MAIN_FILE))) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Copy(directory,
                    SkillMarker.read(directory).map(SkillMarker::version).orElse(null)));
        } catch (IOException failure) {
            throw refused("Cannot read " + directory + ": " + failure.getClass().getSimpleName());
        }
    }

    private Action action(boolean present, String previous, boolean same) {
        if (!present && previous == null) {
            return Action.INSTALLED;
        }
        return same && version.equals(previous) ? Action.UNCHANGED : Action.UPDATED;
    }

    private static void requireInside(SkillTarget target, Path file) throws CliException, IOException {
        Path current = target.base();
        for (Path part : target.base().relativize(file)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current) && (current.equals(file) || leaves(target.base(), current))) {
                throw refused("Refusing to follow the symbolic link " + current);
            }
        }
    }

    private static boolean leaves(Path base, Path link) throws IOException {
        try {
            return !link.toRealPath().startsWith(base.toRealPath());
        } catch (NoSuchFileException dangling) {
            return true;
        }
    }

    private static void write(Path file, byte[] content) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(".ahem-" + UUID.randomUUID() + ".tmp");
        try {
            Files.write(temp, content, StandardOpenOption.CREATE_NEW);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void deleteIfEmpty(Path directory) throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (DirectoryStream<Path> children = Files.newDirectoryStream(directory)) {
            if (children.iterator().hasNext()) {
                return;
            }
        }
        Files.delete(directory);
    }

    private static String hashOf(Path file) throws IOException, CliException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw refused(file + " is not a regular file");
        }
        return sha256(Files.readAllBytes(file));
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static CliException refused(String detail) {
        return new CliException(CliException.FAILURE, 0, "Skill not changed", detail);
    }

    public enum Action {
        INSTALLED,
        UPDATED,
        UNCHANGED
    }

    public record Installation(Action action, Path directory, String version, String previousVersion,
            List<String> written, List<String> overwritten, List<String> kept) {
    }

    public record Removal(Path directory, boolean managed, List<String> removed, List<String> kept) {
    }

    public record Copy(Path directory, String version) {
    }
}
