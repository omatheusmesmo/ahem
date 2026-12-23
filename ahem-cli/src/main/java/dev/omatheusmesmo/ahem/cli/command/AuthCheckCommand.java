package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.InfoResponse;
import dev.omatheusmesmo.ahem.cli.AhemApi;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.Settings.AuthMode;
import dev.omatheusmesmo.ahem.cli.StoredSettings;

@CommandDefinition(generateHelp = true, name = "check", description = "Verify that the server accepts the configured credentials")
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
        AuthMode mode = session.settings().authMode();
        StoredSettings stored = session.store().read().orElse(StoredSettings.empty());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("authenticated", true);
        fields.put("server", session.settings().server());
        fields.put("version", info.version());
        fields.put("authMode", mode.label());
        fields.put("role", mode == AuthMode.OAUTH ? stored.role() : null);
        fields.put("expiresAt", mode == AuthMode.OAUTH ? stored.expiresAt() : null);
        session.output().print(fields);
    }
}
