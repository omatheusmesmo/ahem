package dev.omatheusmesmo.ahem.cli.skill;

import java.nio.file.Path;

/**
 * Where a copy of the skill lives. Nothing is written outside {@code base}: the home directory, the
 * project directory or the directory given by the user.
 */
public record SkillTarget(Path base, Path skillsDirectory) {

    public static SkillTarget of(Agent agent, Path base) {
        Path root = base.toAbsolutePath().normalize();
        return new SkillTarget(root, root.resolve(agent.directory()).resolve("skills"));
    }

    public static SkillTarget inDirectory(Path directory) {
        Path root = directory.toAbsolutePath().normalize();
        return new SkillTarget(root, root);
    }

    public Path directory() {
        return skillsDirectory.resolve(SkillBundle.NAME);
    }

    public enum Agent {
        CLAUDE(".claude"),
        AGENTS(".agents");

        private final String directory;

        Agent(String directory) {
            this.directory = directory;
        }

        String directory() {
            return directory;
        }
    }
}
