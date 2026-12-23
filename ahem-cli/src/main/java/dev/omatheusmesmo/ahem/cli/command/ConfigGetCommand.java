package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredSettings;

@CommandDefinition(generateHelp = true, name = "get", description = "Read one setting from the global CLI configuration file")
public class ConfigGetCommand extends LocalCommand {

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
        StoredSettings stored = session.store().read().orElse(StoredSettings.empty());
        Object value = switch (key) {
            case "server" -> stored.server();
            case "output" -> stored.output();
            case "pretty" -> stored.pretty();
            case "no-color" -> stored.noColor();
            case "default-series" -> stored.defaultSeries();
            case "api-key" -> throw CliException.usage("API key cannot be read with config get; use ahem auth check");
            default -> throw CliException.usage("Unknown config key: " + key
                    + " (expected server, output, pretty, no-color or default-series)");
        };
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("key", key);
        fields.put("value", value);
        session.output().print(fields);
    }
}
