package dev.omatheusmesmo.ahem.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.hyperfoil.tools.jjq.mapper.JqMapper;

/** A zip file system stands for a file system without POSIX permissions. */
class ProfileStoreTest {

    @Test
    void aFileSystemWithoutPosixPermissionsIsWrittenAndReported(@TempDir Path directory)
            throws IOException, CliException {
        URI archive = URI.create("jar:" + directory.resolve("files.zip").toUri());
        try (FileSystem files = FileSystems.newFileSystem(archive, Map.of("create", "true"))) {
            ProfileStore store = store(files.getPath("/home/config.json"));

            store.save(new StoredProfile("bob", "http://localhost", "BOB_KEY", null));

            assertFalse(store.protectsFile());
            assertEquals("BOB_KEY", store.find("bob").orElseThrow().apiKeyEnv());
        }
    }

    private static ProfileStore store(Path configFile) {
        CliConfig config = new CliConfig() {

            @Override
            public String version() {
                return "test";
            }

            @Override
            public String commit() {
                return "test";
            }

            @Override
            public String sourceUrl() {
                return "test";
            }

            @Override
            public String server() {
                return "http://localhost";
            }

            @Override
            public Optional<Path> configFile() {
                return Optional.of(configFile);
            }

            @Override
            public Optional<Path> historyFile() {
                return Optional.empty();
            }
        };
        JqMapper mapper = JqMapper.create();
        return new ProfileStore(new SettingsStore(config, mapper), mapper);
    }
}
