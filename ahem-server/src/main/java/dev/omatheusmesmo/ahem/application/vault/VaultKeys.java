package dev.omatheusmesmo.ahem.application.vault;

import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import io.quarkus.runtime.StartupEvent;

/**
 * The encryption keys of the {@code config} vault provider, read from the configuration and checked
 * once. When {@code config} is the active provider, a wrong or missing active key stops the server
 * at startup, with a message that never contains key material.
 */
@ApplicationScoped
public class VaultKeys {

    private static final int KEY_BYTES = 32;
    private static final String ALGORITHM = "AES";
    private static final String HOW_TO_MAKE_ONE = " It is 32 random bytes in base64, for example the output of:"
            + " openssl rand -base64 32";

    private final Map<Integer, SecretKey> keys;
    private final int activeVersion;
    private final boolean requiredActive;

    @Inject
    public VaultKeys(VaultConfig config) {
        this(configured(config), config.activeKeyVersion(),
                ConfigKeyProvider.PROVIDER_ID.equals(config.provider().strip()));
    }

    public VaultKeys(Map<String, String> encodedKeys, int activeVersion) {
        this(encodedKeys, activeVersion, true);
    }

    private VaultKeys(Map<String, String> encodedKeys, int activeVersion, boolean requiredActive) {
        Map<Integer, SecretKey> parsed = new HashMap<>();
        encodedKeys.forEach((version, encoded) -> {
            if (encoded != null && !encoded.isBlank()) {
                parsed.put(versionOf(version), keyOf(version, encoded.strip()));
            }
        });
        if (requiredActive && !parsed.containsKey(activeVersion)) {
            throw new IllegalStateException("ahem.vault.keys." + activeVersion + " is not set, and it is the active"
                    + " vault key (ahem.vault.active-key-version=" + activeVersion + ")." + HOW_TO_MAKE_ONE);
        }
        this.keys = Map.copyOf(parsed);
        this.activeVersion = activeVersion;
        this.requiredActive = requiredActive;
    }

    private static Map<String, String> configured(VaultConfig config) {
        Map<String, String> configured = new HashMap<>();
        config.keys().forEach((version, encoded) -> encoded.ifPresent(key -> configured.put(version, key)));
        return configured;
    }

    void onStart(@Observes StartupEvent started) {
    }

    public boolean isConfigured() {
        return !keys.isEmpty();
    }

    public boolean hasActiveKey() {
        return keys.containsKey(activeVersion);
    }

    public int activeVersion() {
        return activeVersion;
    }

    public SecretKey active() {
        return keys.get(activeVersion);
    }

    public SecretKey key(int version) {
        SecretKey key = keys.get(version);
        if (key == null) {
            throw new UnknownVaultKeyException(version);
        }
        return key;
    }

    boolean isRequiredActive() {
        return requiredActive;
    }

    private static int versionOf(String version) {
        try {
            int parsed = Integer.parseInt(version);
            if (parsed > 0) {
                return parsed;
            }
        } catch (NumberFormatException notANumber) {
            throw invalidVersion(version);
        }
        throw invalidVersion(version);
    }

    private static IllegalStateException invalidVersion(String version) {
        return new IllegalStateException("ahem.vault.keys." + version + ": a vault key version is a positive whole"
                + " number, such as ahem.vault.keys.1");
    }

    private static SecretKey keyOf(String version, String encoded) {
        byte[] material;
        try {
            material = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException notBase64) {
            throw new IllegalStateException("ahem.vault.keys." + version + " is not valid base64." + HOW_TO_MAKE_ONE);
        }
        try {
            if (material.length != KEY_BYTES) {
                throw new IllegalStateException("ahem.vault.keys." + version + " decodes to " + material.length
                        + " bytes, and an AES-256 key has " + KEY_BYTES + "." + HOW_TO_MAKE_ONE);
            }
            return new SecretKeySpec(material, ALGORITHM);
        } finally {
            Arrays.fill(material, (byte) 0);
        }
    }
}
