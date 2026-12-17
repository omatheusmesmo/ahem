package io.github.omatheusmesmo.ahem.support;

import java.util.Map;

import io.quarkus.elytron.security.common.BcryptUtil;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Gives the application under test, also the packaged one of the integration tests, a bootstrap API
 * key and an admin password. Both are made up for the tests and open nothing else.
 */
public class SecurityTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String ADMIN_KEY = "ahm_test-only-bootstrap-key-000000000000000000";
    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "test-only-password";
    private static final int LOWEST_BCRYPT_COST = 4;

    @Override
    public Map<String, String> start() {
        return Map.of(
                "ahem.bootstrap.api-key", ADMIN_KEY,
                "ahem.admin.password-hash", BcryptUtil.bcryptHash(ADMIN_PASSWORD.toCharArray(), LOWEST_BCRYPT_COST),
                "quarkus.http.auth.session.encryption-key", "test-only-session-encryption-key");
    }

    @Override
    public void stop() {
    }
}
