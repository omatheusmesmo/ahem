package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.InfoResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "check", description = "Verify that the server accepts the configured API key")
public class AuthCheckCommand extends AhemCommand {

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
        fields.put("authenticated", true);
        fields.put("server", session.settings().server());
        fields.put("version", info.version());
        session.output().print(fields);
    }
}
