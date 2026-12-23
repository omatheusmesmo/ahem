package dev.omatheusmesmo.ahem.cli.command;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Mixin;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredSettings;

@CommandDefinition(generateHelp = true, name = "set", description = "Set one global CLI configuration value")
public class ConfigSetCommand extends LocalCommand {

    @Mixin
    GlobalOptions options;

    @Arguments(description = "Setting key and value (server, output, pretty, no-color or default-series)")
    List<String> args;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        if (args == null || args.size() != 2) {
            throw CliException.usage("Pass <key> and <value>");
        }
        String key = args.get(0);
        String rawValue = args.get(1);
        StoredSettings existing = session.store().read().orElse(StoredSettings.empty());
        Object storedValue;
        StoredSettings updated;
        switch (key) {
            case "server" -> {
                String normalized = validateServer(rawValue);
                updated = existing.withServer(normalized);
                storedValue = normalized;
            }
            case "output" -> {
                String normalized = validateOutput(rawValue);
                updated = existing.withOutput(normalized);
                storedValue = normalized;
            }
            case "pretty" -> {
                boolean normalized = parseBoolean("pretty", rawValue);
                updated = existing.withPretty(normalized);
                storedValue = normalized;
            }
            case "no-color" -> {
                boolean normalized = parseBoolean("no-color", rawValue);
                updated = existing.withNoColor(normalized);
                storedValue = normalized;
            }
            case "default-series" -> {
                String normalized = requireNonBlank("default-series", rawValue);
                updated = existing.withDefaultSeries(normalized);
                storedValue = normalized;
            }
            case "api-key" -> throw CliException.usage("Use ahem auth set to store the API key");
            default -> throw CliException.usage("Unknown config key: " + key
                    + " (expected server, output, pretty, no-color or default-series)");
        }
        session.store().write(updated);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("key", key);
        fields.put("value", storedValue);
        fields.put("file", session.store().configFile().toString());
        session.output().print(fields);
    }

    private static String validateServer(String raw) throws CliException {
        String value = requireNonBlank("server", raw);
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw CliException.usage("server must be an http:// or https:// URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null || uri.getHost().isBlank()) {
            throw CliException.usage("server must be an http:// or https:// URL");
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String validateOutput(String raw) throws CliException {
        String value = requireNonBlank("output", raw);
        if (!"json".equals(value) && !"table".equals(value)) {
            throw CliException.usage("output must be json or table");
        }
        return value;
    }

    private static boolean parseBoolean(String key, String raw) throws CliException {
        String value = requireNonBlank(key, raw);
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        throw CliException.usage(key + " must be true or false");
    }

    private static String requireNonBlank(String key, String raw) throws CliException {
        if (raw == null || raw.isBlank()) {
            throw CliException.usage(key + " must not be blank");
        }
        return raw.strip();
    }
}
