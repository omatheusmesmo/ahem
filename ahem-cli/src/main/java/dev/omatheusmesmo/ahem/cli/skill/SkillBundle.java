package dev.omatheusmesmo.ahem.cli.skill;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * The Agent Skill packaged in the CLI. The files are listed here because classpath directories cannot
 * be listed in a native executable.
 */
public final class SkillBundle {

    public static final String NAME = "ahem";
    public static final String MAIN_FILE = "SKILL.md";
    public static final List<String> FILES = List.of(MAIN_FILE, "references/cli.md", "references/mcp.md",
            "references/kit.md");

    private static final String ROOT = "skill/" + NAME + "/";

    private SkillBundle() {
    }

    public static byte[] read(String file) {
        if (!FILES.contains(file)) {
            throw new IllegalArgumentException("Not a file of the skill: " + file);
        }
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(ROOT + file)) {
            if (stream == null) {
                throw new IllegalStateException("The skill file " + file + " is not packaged");
            }
            return stream.readAllBytes();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
