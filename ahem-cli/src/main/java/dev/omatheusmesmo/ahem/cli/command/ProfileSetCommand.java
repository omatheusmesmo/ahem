package dev.omatheusmesmo.ahem.cli.command;

import java.net.URI;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Mixin;
import org.aesh.command.option.Option;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.ProfileStore;
import dev.omatheusmesmo.ahem.cli.Session;
import dev.omatheusmesmo.ahem.cli.StoredProfile;
import io.quarkus.arc.Arc;

@CommandDefinition(name = "set", generateHelp = true, description = "Create or replace a profile from --server and a reference to its API key")
public class ProfileSetCommand extends LocalCommand {

    private static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final String KEY_PREFIX = "ahm_";

    @Mixin
    GlobalOptions options;

    @Argument(description = "Profile name")
    String name;

    @Option(name = "api-key-env", description = "Name of the environment variable that holds the API key (NAME_FILE works too)")
    String apiKeyEnv;

    @Option(name = "api-key-file", description = "File that holds the API key")
    String apiKeyFile;

    @Override
    protected GlobalOptions options() {
        return options;
    }

    @Override
    protected void run(Session session) throws CliException {
        ProfileStore.requireName(name);
        if (options.apiKey() != null) {
            throw CliException.usage("A profile never holds the key: use --api-key-env or --api-key-file");
        }
        if ((apiKeyEnv == null) == (apiKeyFile == null)) {
            throw CliException.usage("Pass exactly one of --api-key-env or --api-key-file");
        }
        StoredProfile profile = new StoredProfile(name, server(options.server()), variable(apiKeyEnv),
                file(apiKeyFile));
        ProfileStore profiles = Arc.container().instance(ProfileStore.class).get();
        profiles.save(profile);
        if (!profiles.protectsFile()) {
            System.err.println("Warning: this file system has no POSIX permissions, restrict access to "
                    + profiles.file() + " yourself");
        }
        Map<String, Object> fields = new LinkedHashMap<>(ProfileListCommand.fields(profile));
        fields.put("file", profiles.file().toString());
        session.output().print(fields);
    }

    private static String server(String raw) throws CliException {
        if (raw == null) {
            throw CliException.usage("Pass the server of the profile with --server");
        }
        String value = raw.strip();
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw invalidServer();
        }
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null || uri.getRawUserInfo() != null) {
            throw invalidServer();
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static CliException invalidServer() {
        return CliException.usage("--server must be an http:// or https:// URL without credentials");
    }

    private static String variable(String raw) throws CliException {
        if (raw != null && (!VARIABLE.matcher(raw).matches() || raw.startsWith(KEY_PREFIX))) {
            throw CliException.usage("--api-key-env takes the name of an environment variable, not the key");
        }
        return raw;
    }

    private static String file(String raw) throws CliException {
        if (raw == null) {
            return null;
        }
        if (raw.isBlank() || raw.startsWith(KEY_PREFIX)) {
            throw CliException.usage("--api-key-file takes the path of a file, not the key");
        }
        try {
            return Path.of(raw).toAbsolutePath().normalize().toString();
        } catch (InvalidPathException invalid) {
            throw CliException.usage("--api-key-file is not a valid path");
        }
    }
}
