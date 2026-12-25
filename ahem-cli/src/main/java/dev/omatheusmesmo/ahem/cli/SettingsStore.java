package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.enterprise.context.ApplicationScoped;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class SettingsStore {

    private static final String AHEM_CONFIG = "AHEM_CONFIG";
    private static final String XDG_CONFIG_HOME = "XDG_CONFIG_HOME";
    private static final String XDG_STATE_HOME = "XDG_STATE_HOME";

    private final CliConfig config;
    private final JqMapper mapper;
    private final ReentrantLock sessionThreads = new ReentrantLock();

    /** A change to the stored settings, applied to what the file holds at the time of the write. */
    @FunctionalInterface
    public interface Change {

        StoredSettings apply(StoredSettings stored) throws CliException;
    }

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

    /**
     * The only way to change the configuration file. The settings are read, changed and written while no other command
     * holds the stored session, so a change never brings back a token that a refresh has replaced.
     */
    public void update(Change change) throws CliException {
        holdingSession(() -> {
            requireReadable();
            write(change.apply(read().orElse(StoredSettings.empty())));
            return null;
        });
    }

    private void write(StoredSettings settings) throws CliException {
        Path file = configFile();
        try {
            OwnerOnlyFiles.write(file, mapper.toJsonBytes(settings));
        } catch (IOException e) {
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

    /**
     * Runs {@code action} once no other command holds the stored session. Whoever replaces a single-use token reads
     * it again inside the action, and writes the new one before the action ends. A thread that already holds the session
     * runs the action at once, because the file cannot be locked twice by one process.
     */
    <T> T holdingSession(SessionLock.Action<T> action) throws CliException {
        if (sessionThreads.isHeldByCurrentThread()) {
            return action.run();
        }
        Path file = lockFile();
        try {
            return SessionLock.holding(sessionThreads, file, action);
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0, "Cannot lock the configuration file", file.toString());
        }
    }

    public Path lockFile() {
        Path file = configFile();
        return file.resolveSibling(file.getFileName() + ".lock");
    }

    public boolean clear() throws CliException {
        return holdingSession(this::delete);
    }

    private boolean delete() throws CliException {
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
