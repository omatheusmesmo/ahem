package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.SettingsStore;

@CommandDefinition(generateHelp = true, name = "unset", description = "Clear one setting from the global CLI configuration file")
public class ConfigUnsetCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Argument(required = true, description = "Setting key: server, output, pretty, no-color or default-series")
    String key;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        SettingsStore.Change change = switch (key) {
            case "server" -> stored -> stored.withServer(null);
            case "output" -> stored -> stored.withOutput(null);
            case "pretty" -> stored -> stored.withPretty(null);
            case "no-color" -> stored -> stored.withNoColor(null);
            case "default-series" -> stored -> stored.withDefaultSeries(null);
            case "api-key" -> throw CliException.usage("Use ahem auth clear to remove the stored API key");
            default -> throw CliException.usage("Unknown config key: " + key
                    + " (expected server, output, pretty, no-color or default-series)");
        };
        session.store().update(change);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("unset", key);
        fields.put("file", session.store().configFile().toString());
        session.output().print(fields);
    }
}
