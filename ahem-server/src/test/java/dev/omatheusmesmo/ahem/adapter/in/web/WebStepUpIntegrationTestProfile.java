package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Same step-up settings as {@link WebStepUpTestProfile}, without a database name: the packaged
 * application is built once, so its datasource name is build-time and cannot differ per test class.
 * Each integration test class already gets its own Dev Services database.
 */
public class WebStepUpIntegrationTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.step-up.max-age", "PT5S",
                "ahem.security.step-up.bulk-approve-threshold", "1",
                "quarkus.scheduler.enabled", "false");
    }
}
