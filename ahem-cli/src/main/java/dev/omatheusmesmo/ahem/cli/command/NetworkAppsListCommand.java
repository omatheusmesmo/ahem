package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.NetworkAppResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "list", generateHelp = true, description = "List your developer apps; secrets are never returned")
public class NetworkAppsListCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        List<NetworkAppResponse> apps = session.api().call(session.settings(),
                (api, authorization) -> api.networkApps(authorization));
        session.output().printList(apps.stream().map(NetworkAppsListCommand::fields).toList());
    }

    static Map<String, Object> fields(NetworkAppResponse app) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("network", app.network());
        fields.put("clientId", app.clientId());
        if (app.configurationId() != null) {
            fields.put("configurationId", app.configurationId());
        }
        fields.put("createdAt", app.createdAt() == null ? null : app.createdAt().toString());
        fields.put("updatedAt", app.updatedAt() == null ? null : app.updatedAt().toString());
        return fields;
    }
}
