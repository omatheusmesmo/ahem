package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Enrols the admin in this profile's own database, so the TOTP state never reaches the database that the
 * other test classes share. The step-up window is a few seconds, so that the test can wait for it to expire.
 */
public class OAuthApproverStepUpTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.step-up.max-age", "PT5S",
                "ahem.security.lockout.max-attempts", "10",
                "ahem.security.lockout.duration", "PT0S",
                "ahem.security.lockout.base-delay", "PT0S",
                "quarkus.datasource.devservices.db-name", "ahem_oauth_approver_step_up");
    }
}
