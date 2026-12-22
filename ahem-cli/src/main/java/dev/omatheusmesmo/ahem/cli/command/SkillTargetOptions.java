package dev.omatheusmesmo.ahem.cli.command;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliConfig;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller;
import dev.omatheusmesmo.ahem.cli.skill.SkillTarget;
import dev.omatheusmesmo.ahem.cli.skill.SkillTarget.Agent;
import io.quarkus.arc.Arc;

public class SkillTargetOptions {

    @Option(name = "target", description = "claude (.claude/skills, the default) or agents (.agents/skills)")
    String target;

    @Option(name = "scope", description = "user (your home directory, the default) or project (the current directory)")
    String scope;

    @Option(name = "dir", description = "Skills directory to use instead of --target and --scope")
    String dir;

    static SkillInstaller installer() {
        return new SkillInstaller(Arc.container().instance(CliConfig.class).get().version());
    }

    boolean unspecified() {
        return target == null && scope == null && dir == null;
    }

    SkillTarget resolve() throws CliException {
        if (dir != null) {
            if (target != null || scope != null) {
                throw CliException.usage("--dir cannot be combined with --target or --scope");
            }
            if (dir.isBlank()) {
                throw CliException.usage("--dir needs a directory");
            }
            try {
                return SkillTarget.inDirectory(Path.of(dir));
            } catch (InvalidPathException invalid) {
                throw CliException.usage("--dir is not a valid path");
            }
        }
        Agent agent = switch (target == null ? "claude" : target) {
            case "claude" -> Agent.CLAUDE;
            case "agents" -> Agent.AGENTS;
            default -> throw CliException.usage("--target must be claude or agents");
        };
        Path base = switch (scope == null ? "user" : scope) {
            case "user" -> home();
            case "project" -> project();
            default -> throw CliException.usage("--scope must be user or project");
        };
        return SkillTarget.of(agent, base);
    }

    static List<SkillTarget> knownTargets() {
        List<SkillTarget> targets = new ArrayList<>();
        for (Agent agent : Agent.values()) {
            targets.add(SkillTarget.of(agent, home()));
            if (!project().toAbsolutePath().equals(home().toAbsolutePath())) {
                targets.add(SkillTarget.of(agent, project()));
            }
        }
        return targets;
    }

    private static Path home() {
        return Path.of(System.getProperty("user.home"));
    }

    private static Path project() {
        return Path.of("").toAbsolutePath();
    }
}
