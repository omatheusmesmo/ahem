package dev.omatheusmesmo.ahem.cli.command;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliConfig;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.skill.SkillBundle;
import io.quarkus.arc.Arc;

@CommandDefinition(generateHelp = true, name = "show", description = "Print SKILL.md, or a reference file of the skill")
public class SkillShowCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Option(name = "file", description = "Reference file to print, for example references/cli.md")
    String file;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        String name = file == null ? SkillBundle.MAIN_FILE : file;
        if (!SkillBundle.FILES.contains(name)) {
            throw CliException.usage("--file must be one of " + String.join(", ", SkillBundle.FILES));
        }
        String content = new String(SkillBundle.read(name), StandardCharsets.UTF_8);
        if (!"json".equals(options.rawOutput())) {
            System.out.print(content);
            return;
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", SkillBundle.NAME);
        fields.put("version", Arc.container().instance(CliConfig.class).get().version());
        fields.put("file", name);
        fields.put("content", content);
        session.output().print(fields);
    }
}
