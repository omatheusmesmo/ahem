package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.api.UserSettingsResponse;
import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;

@CommandDefinition(name = "show", generateHelp = true, description = "Show your settings; the webhook address and secret are never returned")
public class SettingsShowCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        session.output().print(fields(session.api().call(session.settings(),
                (api, authorization) -> api.settings(authorization))));
    }

    static Map<String, Object> fields(UserSettingsResponse settings) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("xMonthlyBudgetUsd", settings.xMonthlyBudgetUsd());
        fields.put("webhookConfigured", settings.webhookConfigured());
        return fields;
    }
}
