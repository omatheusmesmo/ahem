package dev.omatheusmesmo.ahem.cli.command;

import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;

public class GlobalOptions {

    @Option(name = "server", description = "Base URL of the Ahem server (env AHEM_SERVER)")
    String server;

    @Option(name = "api-key", description = "API key sent as a bearer token (env AHEM_API_KEY)")
    String apiKey;

    @Option(name = "profile", description = "Named profile to act as (env AHEM_PROFILE), see config profile")
    String profile;

    @Option(name = "output", description = "Output format: json or table (env AHEM_OUTPUT)")
    String output;

    @Option(name = "pretty", hasValue = false, description = "Indent the JSON output")
    boolean pretty;

    @Option(name = "no-color", hasValue = false, description = "Never emit ANSI escape codes")
    boolean noColor;

    @Option(shortName = 'v', name = "verbose", hasValue = false, description = "Print request lines and the stack trace of an unexpected failure to standard error, with secrets masked; version also prints commit, source URL and licence")
    boolean verbose;

    private Boolean resolvedTable;

    String server() {
        return server;
    }

    String apiKey() {
        return apiKey;
    }

    String profile() {
        return profile;
    }

    String rawOutput() {
        return output;
    }

    boolean pretty() {
        return pretty;
    }

    boolean noColor() {
        return noColor;
    }

    boolean verbose() {
        return verbose;
    }

    void setResolvedTable(boolean value) {
        this.resolvedTable = value;
    }

    boolean table() throws CliException {
        return resolvedTable != null ? resolvedTable : table(output);
    }

    boolean table(String resolvedOutput) throws CliException {
        if ("table".equals(resolvedOutput)) {
            return true;
        }
        if (resolvedOutput == null || "json".equals(resolvedOutput)) {
            return false;
        }
        throw CliException.usage("--output must be json or table");
    }
}
