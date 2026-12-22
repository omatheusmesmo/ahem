package dev.omatheusmesmo.ahem.adapter.in.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import io.smallrye.config.EnvConfigSource;

/**
 * Resolves {@code AHEM_*_FILE} environment variables by reading the referenced file contents and
 * exposing them under the corresponding configuration key (for Docker secrets).
 * <p>
 * {@code X_FILE} behaves exactly like the environment variable {@code X}, also when {@code X} is used only inside an
 * expression and is no member of a {@code @ConfigMapping}. The source name starts with {@link EnvConfigSource#NAME}
 * because SmallRye Config accepts unmapped names under a mapped prefix only from sources named so, and otherwise
 * refuses to start with {@code SRCFG00050}.
 */
public class FileSecretConfigSource extends EnvConfigSource {

    private static final String SOURCE_NAME = NAME + "[FileSecretConfigSource]";
    private static final int ORDINAL = 305;
    private static final String SUFFIX = "_FILE";
    private static final String SESSION_KEY_ALIAS = "AHEM_SESSION_ENCRYPTION_KEY";
    private static final String SESSION_KEY_QUARKUS = "QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY";

    public FileSecretConfigSource() {
        this(System.getenv());
    }

    FileSecretConfigSource(Map<String, String> environment) {
        super(resolveFileSecrets(environment), ORDINAL);
    }

    @Override
    public String getName() {
        return SOURCE_NAME;
    }

    static Map<String, String> resolveFileSecrets(Map<String, String> environment) {
        Map<String, String> resolved = new LinkedHashMap<>();
        if (environment == null || environment.isEmpty()) {
            return resolved;
        }
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            String key = entry.getKey();
            String filePath = entry.getValue();
            if (key == null || !key.endsWith(SUFFIX) || filePath == null || filePath.isBlank()) {
                continue;
            }
            if (!key.startsWith("AHEM_") && !key.startsWith("QUARKUS_")) {
                continue;
            }
            String targetKey = key.substring(0, key.length() - SUFFIX.length());
            if (targetKey.isEmpty()) {
                continue;
            }
            String secretValue = readSecretFile(key, filePath.strip());
            resolved.put(targetKey, secretValue);
            if (SESSION_KEY_ALIAS.equals(targetKey)) {
                resolved.put(SESSION_KEY_QUARKUS, secretValue);
            }
        }
        return resolved;
    }

    private static String readSecretFile(String envVar, String filePath) {
        Path path = Path.of(filePath);
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            return stripTrailingNewlines(raw);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read secret file configured by " + envVar, failure);
        }
    }

    private static String stripTrailingNewlines(String value) {
        int end = value.length();
        while (end > 0 && (value.charAt(end - 1) == '\n' || value.charAt(end - 1) == '\r')) {
            end--;
        }
        return value.substring(0, end);
    }
}
