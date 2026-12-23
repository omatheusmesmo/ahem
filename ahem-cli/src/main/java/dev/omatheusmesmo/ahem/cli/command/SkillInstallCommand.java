package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.skill.SkillInstaller.Installation;

@CommandDefinition(generateHelp = true, name = "install", description = "Write the skill to disk, replacing an older copy")
public class SkillInstallCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Mixin
    SkillTargetOptions location;

    @Option(name = "force", hasValue = false, description = "Overwrite files that were edited or not installed by ahem")
    boolean force;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Installation result = SkillTargetOptions.installer().install(location.resolve(), force);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("action", result.action().name().toLowerCase(Locale.ROOT));
        fields.put("directory", result.directory().toString());
        fields.put("version", result.version());
        fields.put("previousVersion", result.previousVersion());
        fields.put("written", result.written());
        fields.put("overwritten", result.overwritten());
        fields.put("kept", result.kept());
        fields.put("message", message(result));
        session.output().print(fields);
    }

    private static String message(Installation result) {
        String where = " in " + result.directory();
        return switch (result.action()) {
            case INSTALLED -> "Installed the ahem skill " + result.version() + where;
            case UNCHANGED -> "The ahem skill " + result.version() + " is already installed" + where;
            case UPDATED -> "Replaced the ahem skill "
                    + (result.previousVersion() == null ? "of an unknown version" : result.previousVersion())
                    + " with " + result.version() + where;
        };
    }
}
