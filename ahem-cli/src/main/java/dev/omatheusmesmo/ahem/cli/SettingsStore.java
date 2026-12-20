package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class SettingsStore {

    private static final String XDG_CONFIG_HOME = "XDG_CONFIG_HOME";
    private static final String XDG_STATE_HOME = "XDG_STATE_HOME";

    private final CliConfig config;
    private final JqMapper mapper;

    public SettingsStore(CliConfig config, JqMapper mapper) {
        this.config = config;
        this.mapper = mapper;
    }

    public Optional<StoredSettings> read() {
        Path file = configFile();
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.fromJson(Files.readAllBytes(file), StoredSettings.class));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public void write(StoredSettings settings) throws CliException {
        Path file = configFile();
        try {
            Files.createDirectories(file.getParent());
            if (!Files.exists(file)) {
                Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } else {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            }
            Files.write(file, mapper.toJsonBytes(settings));
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0, "Cannot write the configuration file", file.toString());
        }
    }

    public boolean clear() throws CliException {
        try {
            return Files.deleteIfExists(configFile());
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0, "Cannot remove the configuration file",
                    configFile().toString());
        }
    }

    public Path configFile() {
        return config.configFile().orElseGet(() -> base(XDG_CONFIG_HOME, ".config").resolve("ahem").resolve("config.json"));
    }

    public Path historyFile() {
        return config.historyFile()
                .orElseGet(() -> base(XDG_STATE_HOME, ".local/state").resolve("ahem").resolve("history"));
    }

    private static Path base(String variable, String fallback) {
        String value = System.getenv(variable);
        if (value != null && !value.isBlank()) {
            return Path.of(value);
        }
        return Path.of(System.getProperty("user.home")).resolve(fallback);
    }
}
