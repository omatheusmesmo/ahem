package dev.omatheusmesmo.ahem.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.function.UnaryOperator;

/**
 * Reads header values the way the server reads {@code AHEM_*_FILE}: a non blank {@code <name>_FILE}
 * wins over {@code <name>}, the file is UTF-8 and its trailing line breaks are dropped, and an
 * unreadable file is an error.
 */
final class SecretValues {

    private static final String FILE_SUFFIX = "_FILE";

    private SecretValues() {
    }

    static Secret read(HeaderReference reference, UnaryOperator<String> environment) {
        String name = reference.name();
        boolean hasEnv = reference.env() != null && !reference.env().isBlank();
        boolean hasFile = reference.file() != null && !reference.file().isBlank();
        if (hasEnv == hasFile) {
            throw new ProxyConfigurationException(
                    "Proxy header " + name + " needs exactly one of \"env\" or \"file\"");
        }
        if (hasFile) {
            Path path = path(reference.file(), name);
            if (!path.isAbsolute()) {
                throw new ProxyConfigurationException("Proxy header " + name + ": \"file\" must be an absolute path");
            }
            return secret(name, readFile(path, "the file of proxy header " + name));
        }
        String fileVariable = reference.env() + FILE_SUFFIX;
        String filePath = environment.apply(fileVariable);
        if (filePath != null && !filePath.isBlank()) {
            return secret(name, readFile(path(filePath.strip(), name), "the file configured by " + fileVariable));
        }
        String value = environment.apply(reference.env());
        if (value == null || value.isBlank()) {
            throw new ProxyConfigurationException("Proxy header " + name + " has no value: set "
                    + reference.env() + " or " + fileVariable);
        }
        return secret(name, value);
    }

    private static Path path(String raw, String name) {
        try {
            return Path.of(raw);
        } catch (InvalidPathException invalid) {
            throw new ProxyConfigurationException("Proxy header " + name + " points at an invalid path");
        }
    }

    private static String readFile(Path path, String description) {
        try (InputStream in = Files.newInputStream(path)) {
            byte[] bytes = in.readNBytes(HeaderRules.MAX_VALUE_LENGTH + 3);
            String raw = new String(bytes, StandardCharsets.UTF_8);
            int end = raw.length();
            while (end > 0 && (raw.charAt(end - 1) == '\n' || raw.charAt(end - 1) == '\r')) {
                end--;
            }
            return raw.substring(0, end);
        } catch (IOException failure) {
            throw new ProxyConfigurationException("Cannot read " + description);
        }
    }

    private static Secret secret(String name, String value) {
        if (!HeaderRules.isValue(value)) {
            throw new ProxyConfigurationException("The value of proxy header " + name
                    + " must be a single non empty line of printable ASCII, at most "
                    + HeaderRules.MAX_VALUE_LENGTH + " characters");
        }
        return Secret.of(value);
    }
}
