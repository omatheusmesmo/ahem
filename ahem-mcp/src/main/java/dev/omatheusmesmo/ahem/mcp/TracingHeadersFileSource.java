package dev.omatheusmesmo.ahem.mcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.smallrye.config.EnvConfigSource;

/**
 * Reads {@code AHEM_TRACING_HEADERS_FILE} (a Docker secret) as {@code AHEM_TRACING_HEADERS}, the one secret of the
 * MCP server. The name starts with {@link EnvConfigSource#NAME} so that it counts as an environment variable.
 */
public class TracingHeadersFileSource extends EnvConfigSource {

    private static final String SOURCE_NAME = NAME + "[TracingHeadersFileSource]";
    private static final String TARGET = "AHEM_TRACING_HEADERS";
    private static final String VARIABLE = TARGET + "_FILE";
    private static final int ORDINAL = 305;

    public TracingHeadersFileSource() {
        this(System.getenv());
    }

    TracingHeadersFileSource(Map<String, String> environment) {
        super(read(environment), ORDINAL);
    }

    @Override
    public String getName() {
        return SOURCE_NAME;
    }

    static Map<String, String> read(Map<String, String> environment) {
        String file = environment.get(VARIABLE);
        if (file == null || file.isBlank()) {
            return Map.of();
        }
        try {
            return Map.of(TARGET, Files.readString(Path.of(file.strip()), StandardCharsets.UTF_8).stripTrailing());
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read secret file configured by " + VARIABLE, failure);
        }
    }
}
