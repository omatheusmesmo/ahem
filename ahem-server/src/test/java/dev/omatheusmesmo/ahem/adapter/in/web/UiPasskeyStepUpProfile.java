package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Passkeys on, with a step-up window of a few seconds, so that a test can wait for it to expire. */
public class UiPasskeyStepUpProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.passkeys.origin", UiPasskeyProfile.ORIGIN,
                "ahem.security.step-up.max-age", "PT5S",
                "quarkus.scheduler.enabled", "false");
    }
}
