package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class OAuthApproverStepUpTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.security.totp.required", "true",
                "ahem.security.lockout.max-attempts", "10",
                "ahem.security.lockout.duration", "PT0S",
                "ahem.security.lockout.base-delay", "PT0S");
    }
}
