package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.InfoResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(generateHelp = true, name = "info", description = "Show the name, version and build time of the server")
public class InfoCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        InfoResponse info = session.api().call(session.settings(), AhemApi::info);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", info.name());
        fields.put("version", info.version());
        fields.put("buildTime", info.buildTime() == null ? null : info.buildTime().toString());
        fields.put("commit", info.commit());
        fields.put("sourceUrl", info.sourceUrl());
        session.output().print(fields);
    }
}
