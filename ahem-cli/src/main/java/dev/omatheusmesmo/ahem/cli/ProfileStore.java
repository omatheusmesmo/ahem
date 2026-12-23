package dev.omatheusmesmo.ahem.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.arc.Unremovable;

/**
 * The named profiles, in {@code profiles.json} next to the configuration file. A file that others can read or write,
 * or that cannot be parsed, is refused instead of ignored: ignoring it would act as another account.
 */
@ApplicationScoped
@Unremovable
public class ProfileStore {

    private static final String FILE_NAME = "profiles.json";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    private final SettingsStore settings;
    private final JqMapper mapper;

    public ProfileStore(SettingsStore settings, JqMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    public Path file() {
        return settings.configFile().resolveSibling(FILE_NAME);
    }

    /** False where the file system cannot keep others from reading the file. */
    public boolean protectsFile() {
        return OwnerOnlyFiles.supported(file());
    }

    public List<StoredProfile> list() throws CliException {
        Path file = file();
        if (!Files.exists(file)) {
            return List.of();
        }
        requirePrivate(file);
        try {
            StoredProfiles stored = mapper.fromJsonStrict(Files.readAllBytes(file), StoredProfiles.class);
            if (stored == null || stored.profiles() == null || stored.profiles().stream().anyMatch(p -> p == null)) {
                throw invalid(file);
            }
            return stored.profiles();
        } catch (IOException | RuntimeException e) {
            throw invalid(file);
        }
    }

    public Optional<StoredProfile> find(String name) throws CliException {
        return list().stream().filter(profile -> name.equals(profile.name())).findFirst();
    }

    public void save(StoredProfile profile) throws CliException {
        requireName(profile.name());
        List<StoredProfile> profiles = new ArrayList<>(list());
        profiles.removeIf(existing -> profile.name().equals(existing.name()));
        profiles.add(profile);
        profiles.sort(Comparator.comparing(StoredProfile::name, Comparator.nullsLast(Comparator.naturalOrder())));
        write(profiles);
    }

    public boolean remove(String name) throws CliException {
        List<StoredProfile> profiles = new ArrayList<>(list());
        boolean removed = profiles.removeIf(existing -> name.equals(existing.name()));
        if (removed) {
            write(profiles);
        }
        return removed;
    }

    public static void requireName(String name) throws CliException {
        if (name == null || !NAME.matcher(name).matches()) {
            throw CliException.usage(
                    "A profile name has 1 to 64 letters, digits, dots, hyphens or underscores, starting with a letter "
                            + "or digit");
        }
    }

    private void write(List<StoredProfile> profiles) throws CliException {
        Path file = file();
        try {
            OwnerOnlyFiles.write(file, mapper.toJsonBytes(new StoredProfiles(profiles)));
        } catch (IOException e) {
            throw new CliException(CliException.FAILURE, 0, "Cannot write the profile file", file.toString());
        }
    }

    private static void requirePrivate(Path file) throws CliException {
        boolean open;
        try {
            open = OwnerOnlyFiles.openToOthers(file);
        } catch (IOException e) {
            throw invalid(file);
        }
        if (open) {
            throw new CliException(CliException.FAILURE, 0, "Unsafe profile file",
                    file + " can be read or written by other users; run chmod 600 " + file);
        }
    }

    private static CliException invalid(Path file) {
        return new CliException(CliException.FAILURE, 0, "Cannot read the profile file",
                file + " is not a valid profile file; fix it or remove it");
    }
}
