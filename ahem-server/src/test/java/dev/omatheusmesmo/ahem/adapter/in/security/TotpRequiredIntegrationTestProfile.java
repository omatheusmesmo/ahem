package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Same settings as {@link TotpRequiredTestProfile}, without a database name: the packaged application is built
 * once, so its datasource name is build-time and cannot differ per test class. Each integration test class
 * already gets its own Dev Services database.
 */
public class TotpRequiredIntegrationTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.lockout.max-attempts", "3",
                "ahem.security.lockout.duration", "PT5M",
                "ahem.security.lockout.base-delay", "PT0S",
                "ahem.security.step-up.max-age", "PT1S",
                "ahem.security.step-up.bulk-approve-threshold", "1",
                "ahem.security.rate-limit.totp-confirm-per-minute", "5");
    }
}
