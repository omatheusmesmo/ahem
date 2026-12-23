package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * Compiles the passkey probe in and fixes the origin the software authenticator claims. The integration tests need
 * the application built with {@code -Dahem.test.passkey-probe.enabled=true}; the origin is read at run time.
 */
public class PasskeyProbeProfile implements QuarkusTestProfile {

    static final String ORIGIN = "http://localhost:8080";

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "ahem.test.passkey-probe.enabled", "true",
                "ahem.security.passkeys.origin", ORIGIN);
    }
}
