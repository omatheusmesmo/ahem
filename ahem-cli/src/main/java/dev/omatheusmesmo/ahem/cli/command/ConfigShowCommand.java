package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredSettings;

@CommandDefinition(name = "show", description = "Show settings from the global CLI configuration file without revealing secrets")
public class ConfigShowCommand extends AhemCommand {

    @Mixin
    GlobalOptions options;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        StoredSettings stored = session.store().read().orElse(StoredSettings.empty());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("file", session.store().configFile().toString());
        fields.put("server", stored.server());
        fields.put("output", stored.output());
        fields.put("pretty", stored.pretty());
        fields.put("noColor", stored.noColor());
        fields.put("defaultSeries", stored.defaultSeries());
        fields.put("apiKeySet", stored.apiKey() != null && !stored.apiKey().isBlank());
        session.output().print(fields);
    }
}
