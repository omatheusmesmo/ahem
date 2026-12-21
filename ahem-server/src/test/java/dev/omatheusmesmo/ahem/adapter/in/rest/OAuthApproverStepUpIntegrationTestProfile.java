package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Same settings as {@link OAuthApproverStepUpTestProfile}, without a database name: the packaged application
 * is built once, so its datasource name is build-time and cannot differ per test class. Each integration test
 * class already gets its own Dev Services database.
 */
public class OAuthApproverStepUpIntegrationTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.step-up.max-age", "PT5S",
                "ahem.security.lockout.max-attempts", "10",
                "ahem.security.lockout.duration", "PT0S",
                "ahem.security.lockout.base-delay", "PT0S");
    }
}
