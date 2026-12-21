package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Turns TOTP on for the admin and gives the step-up window a few seconds, so that a test can wait for
 * it to expire. The admin enrols in this profile's own database, so the TOTP state never reaches the
 * database that the other test classes share.
 */
public class WebStepUpTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.step-up.max-age", "PT5S",
                "ahem.security.step-up.bulk-approve-threshold", "1",
                "quarkus.datasource.devservices.db-name", "ahem_web_step_up",
                "quarkus.scheduler.enabled", "false");
    }
}
