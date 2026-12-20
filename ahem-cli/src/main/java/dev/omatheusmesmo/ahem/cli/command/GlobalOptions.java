package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;

public class GlobalOptions {

    @Option(name = "server", description = "Base URL of the Ahem server (env AHEM_SERVER)")
    String server;

    @Option(name = "api-key", description = "API key sent as a bearer token (env AHEM_API_KEY)")
    String apiKey;

    @Option(name = "output", description = "Output format: json or table", defaultValue = "json")
    String output;

    @Option(name = "pretty", hasValue = false, description = "Indent the JSON output")
    boolean pretty;

    @Option(name = "no-color", hasValue = false, description = "Never emit ANSI escape codes")
    boolean noColor;

    String server() {
        return server;
    }

    String apiKey() {
        return apiKey;
    }

    boolean pretty() {
        return pretty;
    }

    boolean table() throws CliException {
        if ("table".equals(output)) {
            return true;
        }
        if (output == null || "json".equals(output)) {
            return false;
        }
        throw CliException.usage("--output must be json or table");
    }
}
