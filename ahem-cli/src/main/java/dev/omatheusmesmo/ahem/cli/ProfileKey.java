package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Reads the API key a profile refers to. An environment reference follows the {@code AHEM_*_FILE} convention: a non
 * blank {@code <name>_FILE} wins over {@code <name>}. No message carries the value.
 */
final class ProfileKey {

    private static final String FILE_SUFFIX = "_FILE";
    private static final int MAX_BYTES = 4096;
    private static final Pattern VALUE = Pattern.compile("[!-~]+");

    private ProfileKey() {
    }

    static String read(StoredProfile profile, UnaryOperator<String> environment) throws CliException {
        boolean fromEnvironment = present(profile.apiKeyEnv());
        if (fromEnvironment == present(profile.apiKeyFile())) {
            throw CliException.usage("Profile " + profile.name() + " needs exactly one of apiKeyEnv or apiKeyFile");
        }
        if (!fromEnvironment) {
            return valid(profile, readFile(profile, profile.apiKeyFile()));
        }
        String fileVariable = profile.apiKeyEnv() + FILE_SUFFIX;
        String path = environment.apply(fileVariable);
        if (present(path)) {
            return valid(profile, readFile(profile, path.strip()));
        }
        String value = environment.apply(profile.apiKeyEnv());
        if (!present(value)) {
            throw CliException.usage("Profile " + profile.name() + " has no API key: set " + profile.apiKeyEnv()
                    + " or " + fileVariable);
        }
        return valid(profile, value.strip());
    }

    private static String readFile(StoredProfile profile, String raw) throws CliException {
        try {
            Path path = Path.of(raw);
            if (!path.isAbsolute() || !Files.isRegularFile(path)) {
                throw unreadable(profile, raw);
            }
            try (InputStream in = Files.newInputStream(path)) {
                byte[] bytes = in.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    throw unreadable(profile, raw);
                }
                return new String(bytes, StandardCharsets.UTF_8).strip();
            }
        } catch (IOException | InvalidPathException e) {
            throw unreadable(profile, raw);
        }
    }

    private static String valid(StoredProfile profile, String value) throws CliException {
        if (!VALUE.matcher(value).matches()) {
            throw CliException.usage("The API key of profile " + profile.name()
                    + " must be a single non empty line of printable ASCII without spaces");
        }
        return value;
    }

    private static CliException unreadable(StoredProfile profile, String path) {
        return CliException.usage("Profile " + profile.name() + " cannot read its API key file " + path
                + " (an absolute path to a file of at most " + MAX_BYTES + " bytes)");
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
