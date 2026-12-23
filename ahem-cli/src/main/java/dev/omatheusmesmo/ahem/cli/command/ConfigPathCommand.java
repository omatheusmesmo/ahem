package dev.omatheusmesmo.ahem.cli.command;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "path", description = "Print the path to the global CLI configuration file")
public class ConfigPathCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        Path file = session.store().configFile();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("file", file.toString());
        fields.put("exists", Files.isRegularFile(file));
        session.output().print(fields);
    }
}
