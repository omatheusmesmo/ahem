package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Fixes the origin the software authenticator claims. It is read at run time, so it serves the packaged tests too. */
public class UiPasskeyProfile implements QuarkusTestProfile {

    static final String ORIGIN = "http://localhost:8080";

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("ahem.security.passkeys.origin", ORIGIN);
    }
}
