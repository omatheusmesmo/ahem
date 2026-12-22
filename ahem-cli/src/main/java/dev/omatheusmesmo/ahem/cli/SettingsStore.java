package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class SettingsStore {

    private static final String AHEM_CONFIG = "AHEM_CONFIG";
    private static final String XDG_CONFIG_HOME = "XDG_CONFIG_HOME";
    private static final String XDG_STATE_HOME = "XDG_STATE_HOME";
    private static final Set<PosixFilePermission> OWNER_ONLY = PosixFilePermissions.fromString("rw-------");

    private final CliConfig config;
    private final JqMapper mapper;

    public SettingsStore(CliConfig config, JqMapper mapper) {
        this.config = config;
        this.mapper = mapper;
    }

    /**
     * Empty when there is no file or it is not a configuration. Parsing is strict on purpose: the
     * lenient {@code fromJson} of the mapper accepts truncated text and plain words.
     */
    public Optional<StoredSettings> read() {
        Path file = configFile();
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(mapper.fromJsonStrict(Files.readAllBytes(file), StoredSettings.class));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Fails when the file exists but is not a configuration, instead of ignoring or replacing it. */
    public void requireReadable() throws CliException {
        Path file = configFile();
        if (hasContent(file) && read().isEmpty()) {
            throw new CliException(CliException.FAILURE, 0, "Cannot read the configuration file",
                    file + " is not a valid CLI configuration; fix it or remove it with ahem auth clear");
        }
    }

    public void write(StoredSettings settings) throws CliException {
        requireReadable();
        Path file = configFile();
        Path temp = null;
        try {
            Path parent = file.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            FileAttribute<Set<PosixFilePermission>> attrs = PosixFilePermissions.asFileAttribute(OWNER_ONLY);
            temp = Files.createTempFile(parent, ".ahem-config-", ".tmp", attrs);
            Files.write(temp, mapper.toJsonBytes(settings));
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.setPosixFilePermissions(file, OWNER_ONLY);
        } catch (IOException e) {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                }
            }
            throw new CliException(CliException.FAILURE, 0, "Cannot write the configuration file", file.toString());
        }
    }

    private static boolean hasContent(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0;
        } catch (IOException unreadable) {
            return true;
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
        Optional<Path> configured = config.configFile();
        if (configured.isPresent()) {
            return configured.get();
        }
        String envPath = System.getenv(AHEM_CONFIG);
        if (envPath != null && !envPath.isBlank()) {
            return Path.of(envPath.strip());
        }
        return base(XDG_CONFIG_HOME, ".config").resolve("ahem").resolve("config.json");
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
