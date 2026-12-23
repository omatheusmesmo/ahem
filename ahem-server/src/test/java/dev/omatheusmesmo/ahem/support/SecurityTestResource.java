package dev.omatheusmesmo.ahem.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import dev.omatheusmesmo.ahem.adapter.in.security.Argon2idPasswordHasher;
import dev.omatheusmesmo.ahem.adapter.in.security.RelaxedRateLimits;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Gives the application under test, also the packaged one of the integration tests, a bootstrap API
 * key, an admin password, vault keys, a temporary media directory, the relaxed rate limits and the two database
 * roles: the server connects as the runtime role and migrates as the owner. All are made up for the tests and
 * open nothing else.
 * <p>
 * The values of this resource are the lowest-priority overrides, so a {@code QuarkusTestProfile} that sets the
 * same key wins. In unit tests the profile is a configuration source with the {@code TEST_PROFILE} ordinal
 * (Integer.MAX_VALUE - 500), above the {@code STARTUP_OVERRIDE} ordinal (Integer.MAX_VALUE - 1000) that carries
 * this resource. In integration tests both maps go to the packaged application as system properties, and the
 * profile entries are put last, so they replace the resource entries.
 */
public class SecurityTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String ADMIN_KEY = "ahm_test-only-bootstrap-key-000000000000000000";
    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "test-only-password";
    public static final String VAULT_KEY_1 = base64("test-only-vault-key-number-one-0");
    public static final String VAULT_KEY_2 = base64("test-only-vault-key-number-two-0");
    public static final String PUBLIC_MEDIA_SIGNING_KEY = "test-only-public-media-signing-key";
    public static final int ACTIVE_VAULT_KEY_VERSION = 2;
    public static final String RUNTIME_DB_USER = "ahem_app";
    public static final String RUNTIME_DB_PASSWORD = "test-only-runtime-password";
    public static final String OWNER_DB_USER = "quarkus";
    public static final String OWNER_DB_PASSWORD = "quarkus";
    private static volatile Path mediaRootPath;
    private static final int TEST_ARGON2_MEMORY_KB = 64;
    private static final int TEST_ARGON2_ITERATIONS = 1;
    private static final int TEST_ARGON2_PARALLELISM = 1;

    private Path mediaRoot;
    private Path kitsRoot;

    @Override
    public Map<String, String> start() {
        try {
            mediaRoot = Files.createTempDirectory("ahem-test-media-");
            mediaRootPath = mediaRoot;
            kitsRoot = Files.createTempDirectory("ahem-test-kits-");
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed to create test media directory", failure);
        }
        Map<String, String> properties = new HashMap<>(RelaxedRateLimits.overrides());
        properties.putAll(Map.ofEntries(
                Map.entry("quarkus.datasource.username", RUNTIME_DB_USER),
                Map.entry("quarkus.datasource.password", RUNTIME_DB_PASSWORD),
                Map.entry("AHEM_DB_MIGRATION_USER", OWNER_DB_USER),
                Map.entry("AHEM_DB_MIGRATION_PASSWORD", OWNER_DB_PASSWORD),
                Map.entry("ahem.bootstrap.api-key", ADMIN_KEY),
                Map.entry("ahem.admin.password-hash", new Argon2idPasswordHasher().hash(ADMIN_PASSWORD.toCharArray(),
                        TEST_ARGON2_MEMORY_KB, TEST_ARGON2_ITERATIONS, TEST_ARGON2_PARALLELISM)),
                Map.entry("ahem.security.totp.required", "false"),
                Map.entry("ahem.publishing.grace-period", "PT0S"),
                Map.entry("quarkus.http.auth.session.encryption-key", "test-only-session-encryption-key"),
                Map.entry("ahem.vault.keys.1", VAULT_KEY_1),
                Map.entry("ahem.vault.keys.2", VAULT_KEY_2),
                Map.entry("ahem.vault.active-key-version", String.valueOf(ACTIVE_VAULT_KEY_VERSION)),
                Map.entry("ahem.media.root", mediaRoot.toString()),
                Map.entry("ahem.media.uploads-dir", mediaRoot.resolve(".uploads").toString()),
                Map.entry("ahem.media.min-free-space", "${it.min-free-space:1M}"),
                Map.entry("ahem.kits.root", kitsRoot.toString()),
                Map.entry("ahem.public-media.signing-key", PUBLIC_MEDIA_SIGNING_KEY)));
        return properties;
    }

    @Override
    public void stop() {
        deleteTree(kitsRoot);
        if (mediaRoot != null && Files.exists(mediaRoot)) {
            try (Stream<Path> walk = Files.walk(mediaRoot)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
            } catch (IOException ignored) {
            }
        }
    }

    private static void deleteTree(Path root) {
        if (root != null && Files.exists(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
            } catch (IOException ignored) {
            }
        }
    }

    public static Path mediaRoot() {
        return mediaRootPath;
    }

    private static String base64(String thirtyTwoCharacters) {
        return Base64.getEncoder().encodeToString(thirtyTwoCharacters.getBytes(StandardCharsets.US_ASCII));
    }
}
