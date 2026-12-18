package dev.omatheusmesmo.ahem.kit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

public final class KitFiles {

    static final Set<String> IGNORED_FILE_NAMES = Set.of(
            "POSTAR.md",
            "AGENDA.md",
            "README.md",
            "metrics.csv",
            "ahem.json");

    private KitFiles() {
    }

    static boolean isIgnoredPath(Path root, Path candidate) {
        Path name = candidate.getFileName();
        if (name == null) {
            return true;
        }
        String fileName = name.toString();
        if (fileName.startsWith(".")) {
            return true;
        }
        if (IGNORED_FILE_NAMES.contains(fileName)) {
            return true;
        }
        for (Path part : root.relativize(candidate)) {
            if ("_src".equals(part.toString())) {
                return true;
            }
        }
        return false;
    }

    static String readText(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).strip();
    }

    public static String relativePath(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    static KitMediaRef mediaRef(Path root, Path file) throws IOException {
        return new KitMediaRef(relativePath(root, file), sha256(file), file.getFileName().toString());
    }

    public static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read > 0) {
                        digest.update(buffer, 0, read);
                    }
                }
            }
            return HexFormat.of().formatHex(digest.digest()).toLowerCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static Stream<Path> sortedChildren(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
                    .toList()
                    .stream();
        }
    }
}
