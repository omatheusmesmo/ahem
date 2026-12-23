package dev.omatheusmesmo.ahem.cli.command;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import dev.omatheusmesmo.ahem.cli.CliException;

/**
 * Reads a secret, which is the first line of a file or of standard input. No message carries the value.
 */
final class SecretInput {

    private SecretInput() {
    }

    static String fromFile(String path, int maxLength, String what) throws CliException {
        try (InputStream file = Files.newInputStream(Path.of(path))) {
            return firstLine(file, maxLength, what);
        } catch (IOException | InvalidPathException unreadable) {
            throw CliException.usage("Cannot read the " + what + " file " + path);
        }
    }

    static String firstLine(InputStream input, int maxLength, String what) throws IOException, CliException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int read = input.read();
        while (read != -1 && read != '\n' && line.size() <= maxLength + 1) {
            line.write(read);
            read = input.read();
        }
        return valid(line.toString(StandardCharsets.UTF_8), maxLength, what);
    }

    static String valid(String raw, int maxLength, String what) throws CliException {
        String secret = raw.strip();
        if (secret.isEmpty() || secret.length() > maxLength) {
            throw CliException.usage("The " + what + " must be one line of 1 to " + maxLength + " characters");
        }
        return secret;
    }
}
