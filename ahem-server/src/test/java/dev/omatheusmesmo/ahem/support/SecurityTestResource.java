package dev.omatheusmesmo.ahem.support;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Gives the application under test, also the packaged one of the integration tests, a bootstrap API
 * key, an admin password and vault keys. All are made up for the tests and open nothing else.
 */
public class SecurityTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String ADMIN_KEY = "ahm_test-only-bootstrap-key-000000000000000000";
    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "test-only-password";
    public static final String VAULT_KEY_1 = base64("test-only-vault-key-number-one-0");
    public static final String VAULT_KEY_2 = base64("test-only-vault-key-number-two-0");
    public static final int ACTIVE_VAULT_KEY_VERSION = 2;
    private static final int LOWEST_BCRYPT_COST = 4;

    @Override
    public Map<String, String> start() {
        return Map.of(
                "ahem.bootstrap.api-key", ADMIN_KEY,
                "ahem.admin.password-hash", BcryptUtil.bcryptHash(ADMIN_PASSWORD.toCharArray(), LOWEST_BCRYPT_COST),
                "quarkus.http.auth.session.encryption-key", "test-only-session-encryption-key",
                "ahem.vault.keys.1", VAULT_KEY_1,
                "ahem.vault.keys.2", VAULT_KEY_2,
                "ahem.vault.active-key-version", String.valueOf(ACTIVE_VAULT_KEY_VERSION));
    }

    @Override
    public void stop() {
    }

    private static String base64(String thirtyTwoCharacters) {
        return Base64.getEncoder().encodeToString(thirtyTwoCharacters.getBytes(StandardCharsets.US_ASCII));
    }
}
