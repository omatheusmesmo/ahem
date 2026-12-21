package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class OAuthRegistrationDisabledTestProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("ahem.oauth-server.registration-enabled", "false");
    }
}
