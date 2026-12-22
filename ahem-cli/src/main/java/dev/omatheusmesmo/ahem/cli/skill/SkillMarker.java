package dev.omatheusmesmo.ahem.cli.skill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The record of what was installed: the CLI version and the SHA-256 of each file. A project directory
 * can carry a marker written by someone else, so only paths shaped like skill files are accepted.
 */
record SkillMarker(String version, Map<String, String> files) {

    static final String FILE_NAME = ".ahem-skill";

    private static final int MAX_BYTES = 16 * 1024;
    private static final Pattern VERSION_LINE = Pattern.compile("version ([0-9A-Za-z.+-]{1,64})");
    private static final Pattern ENTRY_LINE = Pattern
            .compile("([0-9a-f]{64}) {2}(SKILL\\.md|references/[a-z0-9][a-z0-9-]*\\.md)");

    static Optional<SkillMarker> read(Path directory) throws IOException {
        Path file = directory.resolve(FILE_NAME);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_BYTES) {
            return Optional.empty();
        }
        String version = null;
        Map<String, String> files = new LinkedHashMap<>();
        for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\n")) {
            Matcher versionLine = VERSION_LINE.matcher(line);
            Matcher entry = ENTRY_LINE.matcher(line);
            if (versionLine.matches()) {
                version = versionLine.group(1);
            } else if (entry.matches()) {
                files.put(entry.group(2), entry.group(1));
            }
        }
        return version == null ? Optional.empty() : Optional.of(new SkillMarker(version, files));
    }

    byte[] toBytes() {
        StringBuilder text = new StringBuilder("version ").append(version).append('\n');
        files.forEach((path, hash) -> text.append(hash).append("  ").append(path).append('\n'));
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }
}
