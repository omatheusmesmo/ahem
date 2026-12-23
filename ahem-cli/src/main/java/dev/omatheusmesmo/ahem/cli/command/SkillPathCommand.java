package dev.omatheusmesmo.ahem.cli.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller;
import dev.omatheusmesmo.ahem.cli.skill.SkillTarget;

@CommandDefinition(generateHelp = true, name = "path", description = "List where the skill is installed")
public class SkillPathCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Mixin
    SkillTargetOptions location;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        SkillInstaller installer = SkillTargetOptions.installer();
        List<SkillTarget> targets = location.unspecified() ? SkillTargetOptions.knownTargets()
                : List.of(location.resolve());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SkillTarget target : targets) {
            installer.find(target).ifPresent(copy -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("directory", copy.directory().toString());
                row.put("version", copy.version());
                row.put("managed", copy.version() != null);
                rows.add(row);
            });
        }
        session.output().printList(rows);
    }
}
