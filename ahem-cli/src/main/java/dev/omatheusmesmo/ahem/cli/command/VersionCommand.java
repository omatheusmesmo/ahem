package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliConfig;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import io.quarkus.arc.Arc;

@CommandDefinition(generateHelp = true, name = "version", description = "Print the CLI version")
public class VersionCommand extends LocalCommand {

    private static final String LICENSE = "AGPL-3.0-only";

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        CliConfig config = Arc.container().instance(CliConfig.class).get();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", "ahem-cli");
        fields.put("version", config.version());
        if (options.verbose()) {
            fields.put("commit", config.commit());
            fields.put("sourceUrl", config.sourceUrl());
            fields.put("license", LICENSE);
        }
        session.output().print(fields);
    }
}
