package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller.Removal;

@CommandDefinition(generateHelp = true, name = "uninstall", description = "Remove only the files that skill install wrote")
public class SkillUninstallCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Mixin
    SkillTargetOptions location;

    @Option(name = "force", hasValue = false, description = "Also remove installed files that were edited")
    boolean force;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Removal result = SkillTargetOptions.installer().uninstall(location.resolve(), force);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("directory", result.directory().toString());
        fields.put("removed", result.removed());
        fields.put("kept", result.kept());
        fields.put("message", message(result));
        session.output().print(fields);
    }

    private static String message(Removal result) {
        if (!result.managed()) {
            return "Nothing to remove: ahem did not install a skill in " + result.directory();
        }
        if (!result.kept().isEmpty()) {
            return "Kept edited files in " + result.directory() + ". Pass --force to remove them";
        }
        return "Removed the ahem skill from " + result.directory();
    }
}
