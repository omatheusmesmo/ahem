package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

class FileSecretConfigSourceTest {

    @Test
    void resolvesSecretsFromFilesAndStripsTrailingNewlines(@TempDir Path tempDir) throws Exception {
        Path vaultKeyFile = tempDir.resolve("vault_key_1");
        Path sessionKeyFile = tempDir.resolve("session_key");
        Files.writeString(vaultKeyFile, "super-secret-vault-key\r\n", StandardCharsets.UTF_8);
        Files.writeString(sessionKeyFile, "super-secret-session-key\n", StandardCharsets.UTF_8);

        FileSecretConfigSource source = new FileSecretConfigSource(Map.of(
                "AHEM_VAULT_KEYS_1_FILE", vaultKeyFile.toString(),
                "AHEM_SESSION_ENCRYPTION_KEY_FILE", sessionKeyFile.toString(),
                "UNRELATED_FILE", tempDir.resolve("missing").toString()));

        assertEquals("super-secret-vault-key", source.getValue("ahem.vault.keys.1"));
        assertEquals("super-secret-session-key", source.getValue("quarkus.http.auth.session.encryption-key"));
    }

    @Test
    void variablesThatNoMappingDeclaresPassTheStrictMappingValidation(@TempDir Path tempDir) throws Exception {
        Path secret = tempDir.resolve("secret");
        Files.writeString(secret, "made-up-secret-that-no-mapping-declares\n", StandardCharsets.UTF_8);
        FileSecretConfigSource source = new FileSecretConfigSource(Map.of(
                "AHEM_SESSION_ENCRYPTION_KEY_FILE", secret.toString(),
                "AHEM_DB_MIGRATION_PASSWORD_FILE", secret.toString()));

        SmallRyeConfig config = assertDoesNotThrow(() -> new SmallRyeConfigBuilder()
                .withSources(source)
                .withMapping(OAuthConfig.class)
                .build());

        assertEquals("made-up-secret-that-no-mapping-declares",
                config.getValue("AHEM_DB_MIGRATION_PASSWORD", String.class));
        assertEquals("made-up-secret-that-no-mapping-declares",
                config.getValue("quarkus.http.auth.session.encryption-key", String.class));
    }

    @Test
    void missingSecretFileFailsFastWithoutLeakingDetails(@TempDir Path tempDir) {
        Path missing = tempDir.resolve("does-not-exist");
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> FileSecretConfigSource.resolveFileSecrets(
                        Map.of("AHEM_VAULT_KEYS_1_FILE", missing.toString())));
        assertTrue(error.getMessage().contains("AHEM_VAULT_KEYS_1_FILE"));
    }
}
