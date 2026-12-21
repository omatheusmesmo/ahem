package dev.omatheusmesmo.ahem.cli;

import io.hyperfoil.tools.jjq.mapper.JqMapped;

@JqMapped
public record StoredSettings(
        String server,
        String apiKey,
        String output,
        Boolean pretty,
        Boolean noColor,
        String defaultSeries) {

    public static StoredSettings empty() {
        return new StoredSettings(null, null, null, null, null, null);
    }

    public StoredSettings withServer(String value) {
        return new StoredSettings(value, apiKey, output, pretty, noColor, defaultSeries);
    }

    public StoredSettings withApiKey(String value) {
        return new StoredSettings(server, value, output, pretty, noColor, defaultSeries);
    }

    public StoredSettings withOutput(String value) {
        return new StoredSettings(server, apiKey, value, pretty, noColor, defaultSeries);
    }

    public StoredSettings withPretty(Boolean value) {
        return new StoredSettings(server, apiKey, output, value, noColor, defaultSeries);
    }

    public StoredSettings withNoColor(Boolean value) {
        return new StoredSettings(server, apiKey, output, pretty, value, defaultSeries);
    }

    public StoredSettings withDefaultSeries(String value) {
        return new StoredSettings(server, apiKey, output, pretty, noColor, value);
    }
}
