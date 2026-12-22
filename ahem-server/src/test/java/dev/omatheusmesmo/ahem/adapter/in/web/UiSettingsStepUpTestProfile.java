package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * A step-up window of a few seconds, so that a test can wait for it to expire.
 */
public class UiSettingsStepUpTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.step-up.max-age", "PT5S",
                "quarkus.datasource.devservices.db-name", "ahem_ui_settings_step_up",
                "quarkus.scheduler.enabled", "false");
    }
}
