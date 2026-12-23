package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * A step-up window of a few seconds, so that a test can wait for it to expire. Without a database name: the
 * packaged application is built once, so its datasource name is build-time.
 */
public class UiSettingsStepUpIntegrationTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.step-up.max-age", "PT5S",
                "quarkus.scheduler.enabled", "false");
    }
}
